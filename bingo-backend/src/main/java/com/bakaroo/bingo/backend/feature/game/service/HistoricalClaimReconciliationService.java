package com.bakaroo.bingo.backend.feature.game.service;

import com.bakaroo.bingo.backend.feature.game.entity.BingoPatternType;
import com.bakaroo.bingo.backend.feature.game.entity.DrawEvent;
import com.bakaroo.bingo.backend.feature.game.entity.GameSession;
import com.bakaroo.bingo.backend.feature.game.entity.GameSessionState;
import com.bakaroo.bingo.backend.feature.game.entity.PrizeEntitlement;
import com.bakaroo.bingo.backend.feature.game.entity.PrizeEntitlementStatus;
import com.bakaroo.bingo.backend.feature.game.entity.WinClaim;
import com.bakaroo.bingo.backend.feature.game.entity.WinClaimStatus;
import com.bakaroo.bingo.backend.feature.game.model.BingoPrizeConfig;
import com.bakaroo.bingo.backend.feature.game.repository.DrawEventRepository;
import com.bakaroo.bingo.backend.feature.game.repository.PrizeEntitlementRepository;
import com.bakaroo.bingo.backend.feature.game.repository.WinClaimRepository;
import com.bakaroo.bingo.backend.common.exception.ConflictException;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import io.swagger.v3.oas.annotations.media.Schema;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class HistoricalClaimReconciliationService {

    @Schema(name = "HistoricalWinClaimClassification")
    public enum Classification {
        PENDING_REVIEW_CLAIM,
        APPROVED_AND_CREDITED_CLAIM,
        REJECTED_CLAIM,
        AUTHORIZED_HISTORICAL_EXPIRED_DISPOSITION,
        AUTHORIZED_HISTORICAL_VOID_DISPOSITION,
        MISSING_CLAIM,
        INCONSISTENT_RECORDS
    }

    @Schema(name = "HistoricalWinClaimEligibleTicket")
    public record EligibleWin(
            Long ticketId,
            BingoPatternType pattern,
            int winningDrawSequence,
            int winnerCount,
            Classification classification,
            Long claimId,
            WinClaimStatus claimStatus,
            Long entitlementId,
            PrizeEntitlementStatus entitlementStatus,
            String issueCode) {
    }

    @Schema(name = "HistoricalWinClaimRecordIssue")
    public record RecordIssue(
            String issueCode, String recordType, Long recordId, Long ticketId, BingoPatternType pattern) {
    }

    @Schema(name = "HistoricalWinClaimReconciliationReport")
    public record Assessment(
            Long sessionId,
            GameSessionState sessionState,
            int drawCount,
            List<EligibleWin> eligibleWins,
            List<RecordIssue> recordIssues,
            Map<String, Long> financialExceptions) {

        public long count(Classification classification) {
            return eligibleWins.stream().filter(win -> win.classification() == classification).count();
        }

        public boolean containsInconsistencies() {
            return !recordIssues.isEmpty()
                    || !financialExceptions.isEmpty()
                    || count(Classification.INCONSISTENT_RECORDS) > 0;
        }

        public boolean hasMissingClaims() {
            return count(Classification.MISSING_CLAIM) > 0;
        }

        public boolean complete() {
            return !containsInconsistencies() && !hasMissingClaims();
        }

        public boolean safeToRecover() {
            return !containsInconsistencies();
        }
    }

    private record Pair(Long ticketId, BingoPatternType pattern) {
    }

    private final GameWinnerService winners;
    private final GameSnapshotMapper snapshots;
    private final DrawEventRepository draws;
    private final WinClaimRepository claims;
    private final PrizeEntitlementRepository entitlements;
    private final GameSettlementReconciliationService settlementReconciliation;

    public HistoricalClaimReconciliationService(
            GameWinnerService winners,
            GameSnapshotMapper snapshots,
            DrawEventRepository draws,
            WinClaimRepository claims,
            PrizeEntitlementRepository entitlements,
            GameSettlementReconciliationService settlementReconciliation) {
        this.winners = winners;
        this.snapshots = snapshots;
        this.draws = draws;
        this.claims = claims;
        this.entitlements = entitlements;
        this.settlementReconciliation = settlementReconciliation;
    }

    @Transactional(readOnly = true)
    public Assessment assess(GameSession session) {
        List<RecordIssue> recordIssues = new ArrayList<>();
        if (session.getState() != GameSessionState.CLOSED) {
            recordIssues.add(new RecordIssue("SESSION_NOT_CLOSED", "SESSION", session.getId(), null, null));
        }

        List<DrawEvent> drawEvents = draws.findBySessionIdOrderBySequenceNoAsc(session.getId());
        if (drawEvents.size() != 75) {
            recordIssues.add(new RecordIssue(
                    "CLOSED_SESSION_DRAW_COUNT_NOT_75", "SESSION", session.getId(), null, null));
        }
        for (int index = 0; index < drawEvents.size(); index++) {
            if (drawEvents.get(index).getSequenceNo() != index + 1) {
                recordIssues.add(new RecordIssue(
                        "DRAW_SEQUENCE_GAP_OR_REORDERING", "DRAW_EVENT",
                        drawEvents.get(index).getId(), null, null));
                break;
            }
        }

        List<BingoPatternType> patterns;
        List<BingoPrizeConfig> prizes;
        try {
            patterns = snapshots.readPatterns(session.getPatternsSnapshotJson());
            prizes = snapshots.readPrizes(session.getPrizesSnapshotJson());
        } catch (IllegalStateException invalidSnapshot) {
            recordIssues.add(new RecordIssue(
                    "SESSION_RULE_SNAPSHOT_UNREADABLE", "SESSION", session.getId(), null, null));
            return new Assessment(session.getId(), session.getState(), drawEvents.size(),
                    List.of(), List.copyOf(recordIssues), Map.of());
        }
        if (patterns.isEmpty()) {
            recordIssues.add(new RecordIssue(
                    "SESSION_HAS_NO_SNAPSHOTTED_PATTERNS", "SESSION", session.getId(), null, null));
        }

        Map<BingoPatternType, BingoPrizeConfig> prizeByPattern = new HashMap<>();
        for (BingoPrizeConfig prize : prizes) {
            if (prizeByPattern.putIfAbsent(prize.prizeType(), prize) != null) {
                recordIssues.add(new RecordIssue(
                        "DUPLICATE_SNAPSHOTTED_PRIZE_PATTERN", "SESSION", session.getId(), null,
                        prize.prizeType()));
            }
        }
        for (BingoPatternType pattern : patterns) {
            if (!prizeByPattern.containsKey(pattern)) {
                recordIssues.add(new RecordIssue(
                        "MISSING_SNAPSHOTTED_PRIZE_FOR_PATTERN", "SESSION", session.getId(), null, pattern));
            }
        }

        List<WinClaim> sessionClaims = claims.findBySessionIdOrderByCreatedAtDesc(session.getId()).stream()
                .filter(claim -> claim.getStatus() != WinClaimStatus.DISQUALIFIED)
                .toList();
        List<PrizeEntitlement> sessionEntitlements = entitlements.findBySessionId(session.getId());
        Map<String, Long> financialExceptions = new TreeMap<>(
                settlementReconciliation.inspect(session.getId()).exceptions());
        boolean financialsReconciled = financialExceptions.isEmpty();
        Map<Pair, List<WinClaim>> claimsByPair = new HashMap<>();
        Map<Pair, List<PrizeEntitlement>> entitlementsByPair = new HashMap<>();
        for (WinClaim claim : sessionClaims) {
            claimsByPair.computeIfAbsent(new Pair(claim.getTicket().getId(), claim.getClaimedPattern()),
                    ignored -> new ArrayList<>()).add(claim);
        }
        for (PrizeEntitlement entitlement : sessionEntitlements) {
            entitlementsByPair.computeIfAbsent(
                    new Pair(entitlement.getTicket().getId(), entitlement.getPrizeType()),
                    ignored -> new ArrayList<>()).add(entitlement);
        }

        Set<Pair> eligiblePairs = new HashSet<>();
        List<EligibleWin> eligibleWins = new ArrayList<>();
        for (BingoPatternType pattern : patterns) {
            if (!prizeByPattern.containsKey(pattern)) {
                continue;
            }
            GameWinnerService.Winners patternWinners;
            try {
                patternWinners = winners.winners(
                        session.getId(), pattern, session.isAllowMultipleWinnersPerPrize());
            } catch (IllegalStateException invalidWinningData) {
                recordIssues.add(new RecordIssue(
                        "WINNING_TICKET_ELIGIBILITY_UNREADABLE", "SESSION", session.getId(), null, pattern));
                continue;
            }
            if (patternWinners.ticketIds().isEmpty()) {
                recordIssues.add(new RecordIssue(
                        "CLOSED_SESSION_PATTERN_HAS_NO_WINNER", "SESSION", session.getId(), null, pattern));
                continue;
            }
            for (Long ticketId : patternWinners.ticketIds()) {
                Pair pair = new Pair(ticketId, pattern);
                eligiblePairs.add(pair);
                List<WinClaim> pairClaims = claimsByPair.getOrDefault(pair, List.of());
                List<PrizeEntitlement> pairEntitlements = entitlementsByPair.getOrDefault(pair, List.of());
                ClassificationResult result = classify(
                        session.getId(), pairClaims, pairEntitlements, session, financialsReconciled);
                eligibleWins.add(new EligibleWin(
                        ticketId,
                        pattern,
                        patternWinners.sequence(),
                        patternWinners.ticketIds().size(),
                        result.classification(),
                        result.claim() == null ? null : result.claim().getId(),
                        result.claim() == null ? null : result.claim().getStatus(),
                        result.entitlement() == null ? null : result.entitlement().getId(),
                        result.entitlement() == null ? null : result.entitlement().getStatus(),
                        result.issueCode()));
            }
        }

        for (WinClaim claim : sessionClaims) {
            Pair pair = new Pair(claim.getTicket().getId(), claim.getClaimedPattern());
            if (!session.getId().equals(claim.getTicket().getSession().getId())
                    || !claim.getClaimant().getId().equals(claim.getTicket().getOwner().getId())
                    || !eligiblePairs.contains(pair)) {
                recordIssues.add(new RecordIssue(
                        "CLAIM_REFERENCES_NONWINNER_OR_MISMATCHED_TICKET", "WIN_CLAIM",
                        claim.getId(), claim.getTicket().getId(), claim.getClaimedPattern()));
            }
        }
        for (PrizeEntitlement entitlement : sessionEntitlements) {
            WinClaim claim = entitlement.getWinClaim();
            if (!session.getId().equals(entitlement.getTicket().getSession().getId())
                    || !entitlement.getTicket().getId().equals(claim.getTicket().getId())
                    || !session.getId().equals(claim.getSession().getId())
                    || entitlement.getPrizeType() != claim.getClaimedPattern()
                    || !entitlement.getClaimant().getId().equals(entitlement.getTicket().getOwner().getId())) {
                recordIssues.add(new RecordIssue(
                        "ENTITLEMENT_REFERENCES_MISMATCHED_CLAIM_OR_TICKET", "PRIZE_ENTITLEMENT",
                        entitlement.getId(), entitlement.getTicket().getId(), entitlement.getPrizeType()));
            }
        }

        eligibleWins.sort(Comparator.comparing(EligibleWin::pattern).thenComparing(EligibleWin::ticketId));
        recordIssues.sort(Comparator.comparing(RecordIssue::issueCode)
                .thenComparing(issue -> issue.recordId() == null ? 0L : issue.recordId()));
        return new Assessment(session.getId(), session.getState(), drawEvents.size(),
                List.copyOf(eligibleWins), List.copyOf(recordIssues),
                Collections.unmodifiableMap(financialExceptions));
    }

    private ClassificationResult classify(
            Long sessionId,
            List<WinClaim> pairClaims,
            List<PrizeEntitlement> pairEntitlements,
            GameSession session,
            boolean financialsReconciled) {
        if (pairClaims.size() > 1 || pairEntitlements.size() > 1) {
            return inconsistent(pairClaims, pairEntitlements, "MULTIPLE_CLAIMS_OR_ENTITLEMENTS_FOR_WIN");
        }
        if (pairClaims.isEmpty()) {
            return pairEntitlements.isEmpty()
                    ? new ClassificationResult(Classification.MISSING_CLAIM, null, null, null)
                    : inconsistent(pairClaims, pairEntitlements, "ENTITLEMENT_WITHOUT_WIN_CLAIM");
        }

        WinClaim claim = pairClaims.getFirst();
        PrizeEntitlement entitlement = pairEntitlements.isEmpty() ? null : pairEntitlements.getFirst();
        if (!claim.getSession().getId().equals(sessionId)
                || !claim.getTicket().getSession().getId().equals(sessionId)
                || !claim.getClaimant().getId().equals(claim.getTicket().getOwner().getId())) {
            return new ClassificationResult(Classification.INCONSISTENT_RECORDS,
                    claim, entitlement, "CLAIM_REFERENCE_MISMATCH");
        }

        boolean reviewed = claim.getReviewedBy() != null && claim.getReviewedAt() != null
                && claim.getReviewNote() != null && !claim.getReviewNote().isBlank();
        switch (claim.getStatus()) {
            case PENDING_REVIEW -> {
                if (claim.isServerValidationPassed() && entitlement == null
                        && claim.getReviewedBy() == null && claim.getReviewedAt() == null) {
                    return new ClassificationResult(Classification.PENDING_REVIEW_CLAIM, claim, null, null);
                }
                return new ClassificationResult(Classification.INCONSISTENT_RECORDS,
                        claim, entitlement, "PENDING_CLAIM_HAS_INVALID_VALIDATION_OR_DISPOSITION");
            }
            case APPROVED -> {
                if (!claim.isServerValidationPassed() || !reviewed || entitlement == null
                        || !entitlementMatches(entitlement, claim)
                        || entitlement.getStatus() != PrizeEntitlementStatus.SETTLED
                        || !financialsReconciled
                        || !matchesHistoricalPrizeAmount(claim, entitlement)) {
                    return new ClassificationResult(Classification.INCONSISTENT_RECORDS,
                            claim, entitlement, "APPROVED_CLAIM_NOT_FINANCIALLY_RECONCILED");
                }
                return new ClassificationResult(
                        Classification.APPROVED_AND_CREDITED_CLAIM, claim, entitlement, null);
            }
            case REJECTED -> {
                if (!reviewed || entitlement != null
                        || (claim.isServerValidationPassed() && !financialsReconciled)) {
                    return new ClassificationResult(Classification.INCONSISTENT_RECORDS,
                            claim, entitlement, "REJECTED_CLAIM_DISPOSITION_INCONSISTENT");
                }
                return new ClassificationResult(Classification.REJECTED_CLAIM, claim, null, null);
            }
            case EXPIRED -> {
                if (!claim.isServerValidationPassed() || !reviewed
                        || (entitlement != null && (!entitlementMatches(entitlement, claim)
                                || entitlement.getStatus() != PrizeEntitlementStatus.VOID
                                || !financialsReconciled
                                || !matchesHistoricalPrizeAmount(claim, entitlement)))) {
                    return new ClassificationResult(Classification.INCONSISTENT_RECORDS,
                            claim, entitlement, "EXPIRED_DISPOSITION_NOT_AUTHORIZED_OR_RECONCILED");
                }
                return new ClassificationResult(
                        Classification.AUTHORIZED_HISTORICAL_EXPIRED_DISPOSITION, claim, entitlement, null);
            }
            case VOID -> {
                if (!claim.isServerValidationPassed() || !reviewed
                        || (entitlement != null && (!entitlementMatches(entitlement, claim)
                                || entitlement.getStatus() != PrizeEntitlementStatus.VOID
                                || !financialsReconciled
                                || !matchesHistoricalPrizeAmount(claim, entitlement)))) {
                    return new ClassificationResult(Classification.INCONSISTENT_RECORDS,
                            claim, entitlement, "VOID_DISPOSITION_NOT_AUTHORIZED_OR_RECONCILED");
                }
                return new ClassificationResult(
                        Classification.AUTHORIZED_HISTORICAL_VOID_DISPOSITION, claim, entitlement, null);
            }
            case FAILED_SERVER_VALIDATION -> {
                return new ClassificationResult(Classification.INCONSISTENT_RECORDS,
                        claim, entitlement, "FAILED_SERVER_VALIDATION_REQUIRES_INVESTIGATION");
            }
            default -> throw new IllegalStateException("Unhandled win claim status: " + claim.getStatus());
        }
    }

    private boolean entitlementMatches(PrizeEntitlement entitlement, WinClaim claim) {
        return entitlement.getWinClaim().getId().equals(claim.getId())
                && entitlement.getSession().getId().equals(claim.getSession().getId())
                && entitlement.getTicket().getId().equals(claim.getTicket().getId())
                && entitlement.getClaimant().getId().equals(claim.getClaimant().getId())
                && entitlement.getPrizeType() == claim.getClaimedPattern();
    }

    private boolean matchesHistoricalPrizeAmount(WinClaim claim, PrizeEntitlement entitlement) {
        try {
            BigDecimal expected = winners.share(claim);
            return expected.compareTo(entitlement.getPrizeAmount()) == 0
                    && claim.getSession().getCurrencySnapshot().equals(entitlement.getCurrency());
        } catch (ConflictException | IllegalStateException invalidHistoricalRules) {
            return false;
        }
    }

    private ClassificationResult inconsistent(
            List<WinClaim> pairClaims, List<PrizeEntitlement> pairEntitlements, String issueCode) {
        return new ClassificationResult(
                Classification.INCONSISTENT_RECORDS,
                pairClaims.isEmpty() ? null : pairClaims.getFirst(),
                pairEntitlements.isEmpty() ? null : pairEntitlements.getFirst(),
                issueCode);
    }

    private record ClassificationResult(
            Classification classification, WinClaim claim, PrizeEntitlement entitlement, String issueCode) {
    }
}
