package com.bakaroo.bingo.backend.feature.admin.service;

import com.bakaroo.bingo.backend.common.exception.NotFoundException;
import com.bakaroo.bingo.backend.common.exception.BadRequestException;
import com.bakaroo.bingo.backend.common.reporting.StableReportPageable;
import com.bakaroo.bingo.backend.feature.admin.dto.*;
import com.bakaroo.bingo.backend.feature.audit.repository.AuditLogRepository;
import com.bakaroo.bingo.backend.feature.audit.dto.AuditLogDetailResponse;
import com.bakaroo.bingo.backend.feature.config.BusinessProperties;
import com.bakaroo.bingo.backend.feature.game.entity.GameSession;
import com.bakaroo.bingo.backend.feature.game.entity.GameSessionState;
import com.bakaroo.bingo.backend.feature.game.repository.DrawEventRepository;
import com.bakaroo.bingo.backend.feature.game.repository.GameSessionRepository;
import com.bakaroo.bingo.backend.feature.game.repository.PrizeEntitlementRepository;
import com.bakaroo.bingo.backend.feature.game.repository.TicketRepository;
import com.bakaroo.bingo.backend.feature.game.repository.WinClaimRepository;
import com.bakaroo.bingo.backend.feature.game.service.GameSnapshotMapper;
import com.bakaroo.bingo.backend.feature.game.service.PrizeCreditControlService;
import com.bakaroo.bingo.backend.feature.game.config.GamePolicyProperties;
import com.bakaroo.bingo.backend.feature.support.entity.SupportTicketStatus;
import com.bakaroo.bingo.backend.feature.support.entity.SupportTicket;
import com.bakaroo.bingo.backend.feature.support.entity.SupportLinkedEntityType;
import com.bakaroo.bingo.backend.feature.support.repository.SupportTicketRepository;
import com.bakaroo.bingo.backend.feature.user.entity.User;
import com.bakaroo.bingo.backend.feature.user.entity.AccountStatus;
import com.bakaroo.bingo.backend.feature.user.entity.UserIdentityType;
import com.bakaroo.bingo.backend.feature.user.repository.UserRepository;
import com.bakaroo.bingo.backend.feature.wallet.entity.DepositClaimStatus;
import com.bakaroo.bingo.backend.feature.wallet.entity.WithdrawalStatus;
import com.bakaroo.bingo.backend.feature.wallet.repository.DepositClaimRepository;
import com.bakaroo.bingo.backend.feature.wallet.repository.WithdrawalRequestRepository;
import com.bakaroo.bingo.backend.feature.wallet.repository.WalletRepository;
import com.bakaroo.bingo.backend.feature.wallet.repository.WalletTransactionRepository;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.TreeMap;
import java.util.Map;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AdminReadService {

        private final UserRepository userRepository;
        private final WalletRepository walletRepository;
        private final WalletTransactionRepository walletTransactionRepository;
        private final DepositClaimRepository depositClaimRepository;
        private final WithdrawalRequestRepository withdrawalRequestRepository;
        private final TicketRepository ticketRepository;
        private final DrawEventRepository drawEventRepository;
        private final GameSessionRepository gameSessionRepository;
        private final WinClaimRepository winClaimRepository;
        private final PrizeEntitlementRepository prizeEntitlementRepository;
        private final SupportTicketRepository supportTicketRepository;
        private final AuditLogRepository auditLogRepository;
        private final BusinessProperties businessProperties;
        private final GameSnapshotMapper gameSnapshotMapper;
        private final GamePolicyProperties gamePolicyProperties;
        private PrizeCreditControlService prizeCreditControl;

        public AdminReadService(UserRepository userRepository,
                        WalletRepository walletRepository,
                        WalletTransactionRepository walletTransactionRepository,
                        DepositClaimRepository depositClaimRepository,
                        WithdrawalRequestRepository withdrawalRequestRepository,
                        TicketRepository ticketRepository,
                        DrawEventRepository drawEventRepository,
                        GameSessionRepository gameSessionRepository,
                        WinClaimRepository winClaimRepository,
                        PrizeEntitlementRepository prizeEntitlementRepository,
                        SupportTicketRepository supportTicketRepository,
                        AuditLogRepository auditLogRepository,
                        BusinessProperties businessProperties,
                        GameSnapshotMapper gameSnapshotMapper,
                        GamePolicyProperties gamePolicyProperties) {
                this.userRepository = userRepository;
                this.walletRepository = walletRepository;
                this.walletTransactionRepository = walletTransactionRepository;
                this.depositClaimRepository = depositClaimRepository;
                this.withdrawalRequestRepository = withdrawalRequestRepository;
                this.ticketRepository = ticketRepository;
                this.drawEventRepository = drawEventRepository;
                this.gameSessionRepository = gameSessionRepository;
                this.winClaimRepository = winClaimRepository;
                this.prizeEntitlementRepository = prizeEntitlementRepository;
                this.supportTicketRepository = supportTicketRepository;
                this.auditLogRepository = auditLogRepository;
                this.businessProperties = businessProperties;
                this.gameSnapshotMapper = gameSnapshotMapper;
                this.gamePolicyProperties = gamePolicyProperties;
        }

        @Autowired(required = false)
        public void setPrizeCreditControl(PrizeCreditControlService prizeCreditControl) {
                this.prizeCreditControl = prizeCreditControl;
        }

        public AdminDashboardMetricsResponse dashboardMetrics(Set<String> permissions) {
                boolean canViewDeposits = permissions.contains("FINANCE_DEPOSIT_VIEW");
                boolean canViewWithdrawals = permissions.contains("FINANCE_WITHDRAWAL_VIEW");
                boolean canReviewClaims = permissions.contains("GAME_CLAIM_REVIEW");
                boolean canViewSupportTickets = permissions.contains("SUPPORT_TICKET_VIEW");
                BigDecimal playerBalance = permissions.contains("FINANCE_LEDGER_VIEW")
                                ? walletRepository.sumPlayerBalanceByCurrency("ETB")
                                : null;
                Long pendingDepositReviews = canViewDeposits
                                ? depositClaimRepository.countByStatus(DepositClaimStatus.PENDING) : null;
                Long depositsAwaitingConfirmation = canViewDeposits
                                ? depositClaimRepository.countByStatus(DepositClaimStatus.COMPLETION_PENDING) : null;
                Long pendingWithdrawals = canViewWithdrawals
                                ? withdrawalRequestRepository.countByStatus(WithdrawalStatus.PENDING) : null;
                Long withdrawalsAwaitingConfirmation = canViewWithdrawals
                                ? withdrawalRequestRepository.countByStatus(WithdrawalStatus.COMPLETION_PENDING) : null;
                Long supportTicketsNeedingResponse = canViewSupportTickets
                                ? supportTicketRepository.countByStatusIn(List.of(
                                                SupportTicketStatus.OPEN, SupportTicketStatus.IN_PROGRESS)) : null;
                return new AdminDashboardMetricsResponse(Instant.now(), businessProperties.zoneId().getId(),
                                userRepository.countByIdentityTypeAndStatus(UserIdentityType.PLAYER, AccountStatus.ACTIVE),
                                canViewDeposits ? pendingDepositReviews + depositsAwaitingConfirmation : null,
                                pendingDepositReviews,
                                depositsAwaitingConfirmation,
                                canReviewClaims ? winClaimRepository.countByStatus(
                                                com.bakaroo.bingo.backend.feature.game.entity.WinClaimStatus.PENDING_REVIEW) : null,
                                gameSessionRepository.countByStateInAndStartedAtIsNotNullAndEndedAtIsNull(
                                                List.of(GameSessionState.STARTED, GameSessionState.DRAWING)),
                                playerBalance,
                                pendingWithdrawals,
                                withdrawalsAwaitingConfirmation,
                                supportTicketsNeedingResponse);
        }

        public AdminDashboardTrendsResponse dashboardTrends(int days) {
                ZoneId zone = businessProperties.zoneId();
                LocalDate end = LocalDate.now(zone);
                LocalDate start = end.minusDays(days - 1L);
                Map<LocalDate, Long> registrations = new TreeMap<>();
                Map<LocalDate, Long> tickets = new TreeMap<>();
                for (LocalDate date = start; !date.isAfter(end); date = date.plusDays(1)) {
                        registrations.put(date, 0L);
                        tickets.put(date, 0L);
                }
                Instant startAt = start.atStartOfDay(zone).toInstant();
                Instant endExclusive = end.plusDays(1).atStartOfDay(zone).toInstant();
                userRepository.findByCreatedAtGreaterThanEqualAndCreatedAtLessThan(startAt, endExclusive).stream()
                                .filter(User::isPlayerIdentity)
                                .map(user -> user.getCreatedAt().atZone(zone).toLocalDate())
                                .filter(date -> !date.isBefore(start) && !date.isAfter(end))
                                .forEach(date -> registrations.computeIfPresent(date, (key, count) -> count + 1));
                supportTicketRepository.findByCreatedAtGreaterThanEqualAndCreatedAtLessThanOrderByCreatedAtDesc(
                                startAt, endExclusive, Pageable.unpaged()).stream()
                                .map(ticket -> ticket.getCreatedAt().atZone(zone).toLocalDate())
                                .filter(date -> !date.isBefore(start) && !date.isAfter(end))
                                .forEach(date -> tickets.computeIfPresent(date, (key, count) -> count + 1));
                return new AdminDashboardTrendsResponse(zone.getId(),
                                registrations.entrySet().stream()
                                                .map(entry -> new DailyTrendPoint(entry.getKey(), entry.getValue()))
                                                .toList(),
                                tickets.entrySet().stream()
                                                .map(entry -> new DailyTrendPoint(entry.getKey(), entry.getValue()))
                                                .toList());
        }

        public Page<AdminPlayerSummaryResponse> searchPlayers(String query, AccountStatus status, Pageable pageable) {
                String search = query == null || query.isBlank() ? null : query.trim().toLowerCase(Locale.ROOT);
                return userRepository.findUsersByIdentityType(UserIdentityType.PLAYER, search, status, pageable)
                                .map(user -> new AdminPlayerSummaryResponse(user.getId(),
                                user.getDisplayName(), user.getNormalizedPhone(), user.getRoles(), user.getStatus(),
                                user.getCreatedAt(),
                                user.getUpdatedAt(), walletTransactionRepository.countByOwnerId(user.getId()),
                                depositClaimRepository.countByPlayerId(user.getId()),
                                supportTicketRepository.countByRequesterId(user.getId())));
        }

        public AdminPlayerDetailResponse playerDetail(Long playerId) {
                User user = userRepository.findById(playerId)
                                .filter(User::isPlayerIdentity)
                                .orElseThrow(() -> new NotFoundException("PLAYER_NOT_FOUND",
                                                "Player account not found"));
                var wallet = walletRepository.findByOwnerId(user.getId()).orElse(null);
                return new AdminPlayerDetailResponse(user.getId(), user.getDisplayName(), user.getNormalizedPhone(),
                                user.getEmail(), user.getRoles(), user.getStatus(), user.getCreatedAt(),
                                user.getUpdatedAt(), wallet == null ? null : wallet.getCurrency(),
                                wallet == null ? null : wallet.getAvailableBalance(),
                                wallet == null ? null : wallet.getPromotionalBalance(),
                                walletTransactionRepository.countByOwnerId(user.getId()),
                                depositClaimRepository.countByPlayerId(user.getId()),
                                supportTicketRepository.countByRequesterId(user.getId()),
                                ticketRepository.countByOwnerId(user.getId()),
                                winClaimRepository.countByClaimantId(user.getId()));
        }

        @Transactional(readOnly = true)
        public Page<AdminSessionSummaryResponse> sessions(String query, GameSessionState state, Long roomId,
                        Boolean upcoming, Pageable pageable) {
                String normalizedQuery = query == null || query.isBlank() ? null : query.trim().toLowerCase(Locale.ROOT);
                Long sessionId = null;
                if (normalizedQuery != null) {
                        try {
                                sessionId = Long.valueOf(normalizedQuery);
                        } catch (NumberFormatException ignored) {
                                sessionId = null;
                        }
                }
                return gameSessionRepository.searchAdminSessions(normalizedQuery, sessionId, state, roomId, upcoming,
                                Instant.now(), pageable).map(this::toSessionSummary);
        }

        @Transactional(readOnly = true)
        public Page<AdminSessionSummaryResponse> sessionsReport(
                        Instant from, Instant to, String query, GameSessionState state, Pageable pageable) {
                String normalizedQuery = normalizeFilter(query);
                Long numericQuery = null;
                if (normalizedQuery != null) {
                        try {
                                numericQuery = Long.valueOf(normalizedQuery);
                        } catch (NumberFormatException ignored) {
                                numericQuery = null;
                        }
                }
                return gameSessionRepository.reportAdminSessions(from, to, normalizedQuery, numericQuery, state,
                                SupportLinkedEntityType.GAME_SESSION,
                                StableReportPageable.withDefault(pageable, "scheduledStartAt"));
        }

        @Transactional(readOnly = true)
        public List<AdminSessionSummaryResponse> liveSessions() {
                return gameSessionRepository
                                .findByStateInAndStartedAtIsNotNullAndEndedAtIsNullOrderByScheduledStartAtAsc(
                                                List.of(GameSessionState.STARTED, GameSessionState.DRAWING))
                                .stream()
                                .map(this::toSessionSummary)
                                .toList();
        }

        @Transactional(readOnly = true)
        public Page<AdminAuditLogSummaryResponse> auditLogs(Pageable pageable) {
                return auditLogRepository.findAll(pageable).map(this::toAuditLogSummary);
        }

        @Transactional(readOnly = true)
        public Page<AdminAuditLogSummaryResponse> searchAuditLogs(
                                String query,
                                Long actorUserId,
                                Long auditLogId,
                                String action,
                                String targetType,
                                Long targetId,
                                String operationId,
                                Instant from,
                                Instant to,
                                Pageable pageable) {
                if (from != null && to != null && !from.isBefore(to)) {
                                throw new BadRequestException("INVALID_AUDIT_DATE_RANGE",
                                                "Audit search start must be before its end");
                }

                return auditLogRepository.searchAuditLogs(
                                        normalizeFilter(query),
                                        actorUserId,
                                        auditLogId,
                                        normalizeFilter(action),
                                        normalizeFilter(targetType),
                                        targetId,
                                        normalizeFilter(operationId),
                                        from,
                                        to,
                                        StableReportPageable.withDefault(pageable, "createdAt"))
                                        .map(this::toAuditLogSummary);
        }

        @Transactional(readOnly = true)
        public Page<AdminAuditLogSummaryResponse> auditActivityReport(
                        Instant from, Instant to, String query, Pageable pageable) {
                return searchAuditLogs(query, null, null, null, null, null, null, from, to, pageable);
        }

        @Transactional(readOnly = true)
        public AuditLogDetailResponse auditLogDetail(Long auditLogId) {
                var entry = auditLogRepository.findById(auditLogId)
                                .orElseThrow(() -> new NotFoundException("AUDIT_LOG_NOT_FOUND", "Audit log not found"));
                User actor = entry.getActor();
                return new AuditLogDetailResponse(entry.getId(), actor == null ? null : actor.getId(),
                                actor == null ? null : actor.getDisplayName(), entry.getAction(), entry.getTargetType(),
                                entry.getTargetId(), entry.getReason(), entry.getOperationId(), entry.getMetadataJson(),
                                entry.getCreatedAt());
        }

        private AdminAuditLogSummaryResponse toAuditLogSummary(
                        com.bakaroo.bingo.backend.feature.audit.entity.AuditLogEntry entry) {
                User actor = entry.getActor();
                return new AdminAuditLogSummaryResponse(
                                entry.getId(),
                                actor == null ? null : actor.getId(),
                                actor == null ? null : actor.getDisplayName(),
                                entry.getAction(),
                                entry.getTargetType(),
                                entry.getTargetId(),
                                entry.getReason(),
                                entry.getOperationId(),
                                entry.getCreatedAt());
        }

        private String normalizeFilter(String value) {
                if (value == null || value.isBlank()) {
                        return null;
                }
                return value.trim().toLowerCase(Locale.ROOT);
        }

        public Page<AdminReviewQueueItemResponse> reviewQueue(Pageable pageable) {
                return supportTicketRepository.findAll(pageable)
                                .map(ticket -> new AdminReviewQueueItemResponse(ticket.getId(),
                                                "SUPPORT", ticket.getSubject(), ticket.getStatus().name(),
                                                ticket.getPriority().name(),
                                                ticket.getRequester().getId(),
                                                ticket.getAssignedTo() == null ? null : ticket.getAssignedTo().getId(),
                                                ticket.getLinkedEntityId(),
                                                ticket.getLinkedEntityType() == null ? null
                                                                : ticket.getLinkedEntityType().name(),
                                                ticket.getCreatedAt(), ticket.getUpdatedAt()));
        }

        private AdminSessionSummaryResponse toSessionSummary(GameSession session) {
                return new AdminSessionSummaryResponse(session.getId(), session.getRoom().getId(),
                                session.getRoom().getName(),
                                session.getSessionName(), session.getState(), session.getScheduledStartAt(),
                                session.isTicketSalesCloseOnSessionStart()
                                                ? session.getStartedAt() != null && session.getStartedAt().isBefore(session.getScheduledStartAt())
                                                                ? session.getStartedAt() : session.getScheduledStartAt()
                                                : null,
                                session.getStartedAt(),
                                session.getEndedAt(), session.getTicketPriceSnapshot(), session.getPrizePercentageSnapshot(),
                                session.getCurrencySnapshot(),
                                session.getSessionCapacitySnapshot(),
                                ticketRepository.countBySessionId(session.getId()),
                                drawEventRepository.countBySessionId(session.getId()),
                                prizeCreditControl != null && prizeCreditControl.isEnabled(),
                                winClaimRepository.countBySessionId(session.getId()),
                                supportTicketRepository.countByLinkedEntityTypeAndLinkedEntityId(
                                                SupportLinkedEntityType.GAME_SESSION, session.getId()),
                                gameSnapshotMapper.readPrizes(session.getPrizesSnapshotJson()), session.getVersion());
        }

}
