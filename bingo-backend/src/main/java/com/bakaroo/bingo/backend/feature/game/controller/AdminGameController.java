package com.bakaroo.bingo.backend.feature.game.controller;

import com.bakaroo.bingo.backend.common.exception.BadRequestException;
import com.bakaroo.bingo.backend.common.api.PageResponse;
import com.bakaroo.bingo.backend.common.idempotency.IdempotentResult;
import com.bakaroo.bingo.backend.common.validation.ReportRangeValidator;
import com.bakaroo.bingo.backend.common.reporting.StableReportPageable;
import com.bakaroo.bingo.backend.feature.auth.service.BingoUserPrincipal;
import com.bakaroo.bingo.backend.feature.community.dto.CommunityDtos.PrivateGamePolicyDraftRequest;
import com.bakaroo.bingo.backend.feature.community.dto.CommunityDtos.PrivateGamePolicyItemResponse;
import com.bakaroo.bingo.backend.feature.community.dto.CommunityDtos.PrivateGamePolicyResponse;
import com.bakaroo.bingo.backend.feature.community.dto.CommunityDtos.PrivateGamePolicyTransitionRequest;
import com.bakaroo.bingo.backend.feature.community.service.PrivateGamePolicyService;
import com.bakaroo.bingo.backend.feature.game.dto.BingoRoomRequest;
import com.bakaroo.bingo.backend.feature.game.dto.BingoRoomResponse;
import com.bakaroo.bingo.backend.feature.game.dto.DrawEventResponse;
import com.bakaroo.bingo.backend.feature.game.dto.GameDrawPolicyOverviewResponse;
import com.bakaroo.bingo.backend.feature.game.dto.GameDrawPolicyRequest;
import com.bakaroo.bingo.backend.feature.game.dto.GameDrawPolicyValidationResponse;
import com.bakaroo.bingo.backend.feature.game.dto.GameDrawPolicyVersionResponse;
import com.bakaroo.bingo.backend.feature.game.dto.GameSessionRequest;
import com.bakaroo.bingo.backend.feature.game.dto.GameSessionResponse;
import com.bakaroo.bingo.backend.feature.game.dto.GameSessionStateUpdateRequest;
import com.bakaroo.bingo.backend.feature.game.dto.GameSessionUpdateRequest;
import com.bakaroo.bingo.backend.feature.game.dto.GameSettlementReconciliationResponse;
import com.bakaroo.bingo.backend.feature.game.dto.HistoricalClaimRecoveryAssessmentResponse;
import com.bakaroo.bingo.backend.feature.game.dto.HistoricalClaimRecoveryAssessmentSummary;
import com.bakaroo.bingo.backend.feature.game.dto.HistoricalClaimRecoveryProcessRequest;
import com.bakaroo.bingo.backend.feature.game.dto.PrizeEntitlementResponse;
import com.bakaroo.bingo.backend.feature.game.dto.PrizeCreditControlRequest;
import com.bakaroo.bingo.backend.feature.game.dto.PrizeCreditControlResponse;
import com.bakaroo.bingo.backend.feature.game.dto.PrizeCreditRecoveryRequest;
import com.bakaroo.bingo.backend.feature.game.dto.ScheduledSessionStartPolicyRequest;
import com.bakaroo.bingo.backend.feature.game.dto.ScheduledSessionStartPolicyResponse;
import com.bakaroo.bingo.backend.feature.game.dto.SessionWinnerResponse;
import com.bakaroo.bingo.backend.feature.game.dto.TicketResponse;
import com.bakaroo.bingo.backend.feature.game.dto.WinClaimResponse;
import com.bakaroo.bingo.backend.feature.game.dto.WinClaimReviewRequest;
import com.bakaroo.bingo.backend.feature.game.dto.UnclaimedWinResponse;
import com.bakaroo.bingo.backend.feature.game.entity.BingoPatternType;
import com.bakaroo.bingo.backend.feature.game.entity.PrizeEntitlement;
import com.bakaroo.bingo.backend.feature.game.entity.PrizeEntitlementStatus;
import com.bakaroo.bingo.backend.feature.game.entity.WinClaimStatus;
import com.bakaroo.bingo.backend.feature.game.repository.PrizeEntitlementRepository;
import com.bakaroo.bingo.backend.feature.game.service.BingoGameService;
import com.bakaroo.bingo.backend.feature.game.service.GameDrawPolicyService;
import com.bakaroo.bingo.backend.feature.game.service.GameSettlementReconciliationService;
import com.bakaroo.bingo.backend.feature.game.service.HistoricalClaimRecoveryService;
import com.bakaroo.bingo.backend.feature.game.service.PrizeCreditControlService;
import com.bakaroo.bingo.backend.feature.game.service.ScheduledSessionStartPolicyService;
import jakarta.validation.Valid;
import jakarta.servlet.http.HttpServletRequest;
import io.swagger.v3.oas.annotations.tags.Tag;
import io.swagger.v3.oas.annotations.Operation;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.format.annotation.DateTimeFormat;

import java.time.Instant;
import java.util.List;
import java.util.Locale;

@RestController
@RequestMapping("/api/v1/admin")
@PreAuthorize("denyAll()")
@Tag(name = "Game Admin")
public class AdminGameController {

    private final com.bakaroo.bingo.backend.feature.game.config.GamePolicyProperties policy;
    private final ScheduledSessionStartPolicyService scheduledSessionStartPolicy;
    private final PrivateGamePolicyService privateGamePolicy;
    private final BingoGameService bingoGameService;
    private final PrizeEntitlementRepository prizeEntitlementRepository;
    private final PrizeCreditControlService prizeCreditControl;
    private final GameSettlementReconciliationService settlementReconciliation;
    private final HistoricalClaimRecoveryService historicalClaimRecovery;
    private GameDrawPolicyService gameDrawPolicyService;

    @Autowired
    public AdminGameController(BingoGameService bingoGameService,
            PrizeEntitlementRepository prizeEntitlementRepository,
            com.bakaroo.bingo.backend.feature.game.config.GamePolicyProperties policy,
            ScheduledSessionStartPolicyService scheduledSessionStartPolicy,
            PrivateGamePolicyService privateGamePolicy,
            PrizeCreditControlService prizeCreditControl,
            GameSettlementReconciliationService settlementReconciliation,
            HistoricalClaimRecoveryService historicalClaimRecovery) {
        this.policy = policy;
        this.scheduledSessionStartPolicy = scheduledSessionStartPolicy;
        this.privateGamePolicy = privateGamePolicy;
        this.bingoGameService = bingoGameService;
        this.prizeEntitlementRepository = prizeEntitlementRepository;
        this.prizeCreditControl = prizeCreditControl;
        this.settlementReconciliation = settlementReconciliation;
        this.historicalClaimRecovery = historicalClaimRecovery;
    }

    @Autowired(required = false)
    public void setGameDrawPolicyService(GameDrawPolicyService gameDrawPolicyService) {
        this.gameDrawPolicyService = gameDrawPolicyService;
    }

    public AdminGameController(BingoGameService bingoGameService,
            PrizeEntitlementRepository prizeEntitlementRepository,
            com.bakaroo.bingo.backend.feature.game.config.GamePolicyProperties policy) {
        this(bingoGameService, prizeEntitlementRepository, policy, null, null, null, null, null);
    }

    @PostMapping("/historical-win-claim-recovery/assessments")
    @PreAuthorize("hasAuthority('GAME_CLAIM_RECOVERY')")
    @Operation(summary = "Create read-only historical win-claim assessments in a bounded batch")
    public List<HistoricalClaimRecoveryAssessmentSummary> assessHistoricalWinClaims(
            @AuthenticationPrincipal BingoUserPrincipal principal,
            @RequestParam(defaultValue = "0") long afterSessionId,
            @RequestParam(defaultValue = "20") int limit) {
        return historicalClaimRecovery.assessNextBatch(principal, afterSessionId, limit);
    }

    @GetMapping("/historical-win-claim-recovery/assessments/{assessmentId}")
    @PreAuthorize("hasAuthority('GAME_CLAIM_RECOVERY')")
    @Operation(summary = "Read an audited historical win-claim assessment")
    public HistoricalClaimRecoveryAssessmentResponse historicalWinClaimAssessment(
            @PathVariable Long assessmentId) {
        return historicalClaimRecovery.getAssessment(assessmentId);
    }

    @PostMapping("/historical-win-claim-recovery/assessments/{assessmentId}/process")
    @PreAuthorize("hasAuthority('GAME_CLAIM_RECOVERY')")
    @Operation(summary = "Recover missing claims from a reviewed assessment without crediting wallets")
    public HistoricalClaimRecoveryAssessmentResponse processHistoricalWinClaimAssessment(
            @PathVariable Long assessmentId,
            @AuthenticationPrincipal BingoUserPrincipal principal,
            @Valid @RequestBody HistoricalClaimRecoveryProcessRequest request) {
        return historicalClaimRecovery.processAssessment(assessmentId, principal, request.reportSha256());
    }

    @GetMapping("/game-policy/scheduled-start")
    @PreAuthorize("hasAuthority('GAME_POLICY_MANAGE')")
    public ScheduledSessionStartPolicyResponse scheduledSessionStartPolicy() {
        return scheduledSessionStartPolicy.current();
    }

    @GetMapping("/game-policy/prize-credit-control")
    @PreAuthorize("hasAuthority('FINANCE_PRIZE_CREDIT_CONTROL')")
    public PrizeCreditControlResponse prizeCreditControl() {
        return prizeCreditControl.current();
    }

    @PutMapping("/game-policy/prize-credit-control")
    @PreAuthorize("hasAuthority('FINANCE_PRIZE_CREDIT_CONTROL')")
    public PrizeCreditControlResponse updatePrizeCreditControl(
            @AuthenticationPrincipal BingoUserPrincipal principal,
            @Valid @RequestBody PrizeCreditControlRequest request) {
        return prizeCreditControl.update(principal.getUser(), request);
    }

    @PostMapping("/prize-entitlements/{id}/recover-credit")
    @PreAuthorize("hasAuthority('FINANCE_PRIZE_CREDIT_CONTROL')")
    public ResponseEntity<PrizeEntitlementResponse> recoverHistoricalPrizeCredit(
            @PathVariable Long id,
            @AuthenticationPrincipal BingoUserPrincipal principal,
            @Valid @RequestBody PrizeCreditRecoveryRequest request,
            @RequestHeader("Idempotency-Key") String idempotencyKey) {
        IdempotentResult<PrizeEntitlementResponse> result = bingoGameService.recoverHistoricalPrizeCredit(
                id, principal, request, idempotencyKey);
        return ResponseEntity.status(result.statusCode()).body(result.body());
    }

    @GetMapping("/sessions/{sessionId}/settlement-reconciliation")
    @PreAuthorize("hasAuthority('FINANCE_LEDGER_VIEW')")
    public GameSettlementReconciliationResponse settlementReconciliation(@PathVariable Long sessionId) {
        bingoGameService.getSession(sessionId);
        GameSettlementReconciliationService.Result result = settlementReconciliation.inspect(sessionId);
        return new GameSettlementReconciliationResponse(sessionId, result.reconciled(), result.exceptions());
    }

    @PutMapping("/game-policy/scheduled-start")
    @PreAuthorize("hasAuthority('GAME_POLICY_MANAGE')")
    public ResponseEntity<ScheduledSessionStartPolicyResponse> updateScheduledSessionStartPolicy(
            @AuthenticationPrincipal BingoUserPrincipal principal,
            @Valid @RequestBody ScheduledSessionStartPolicyRequest request,
            @RequestHeader("Idempotency-Key") String idempotencyKey) {
        IdempotentResult<ScheduledSessionStartPolicyResponse> result =
                scheduledSessionStartPolicy.update(principal, request, idempotencyKey);
        return ResponseEntity.status(result.statusCode()).body(result.body());
    }

    @GetMapping("/game-policy/draw")
    @PreAuthorize("hasAuthority('GAME_POLICY_MANAGE')")
    public GameDrawPolicyOverviewResponse gameDrawPolicy() {
        return gameDrawPolicyService.current();
    }

    @GetMapping("/game-policy/draw/history")
    @PreAuthorize("hasAuthority('GAME_POLICY_MANAGE')")
    public List<GameDrawPolicyVersionResponse> gameDrawPolicyHistory() {
        return gameDrawPolicyService.history();
    }

    @PostMapping("/game-policy/draw/validate")
    @PreAuthorize("hasAuthority('GAME_POLICY_MANAGE')")
    public GameDrawPolicyValidationResponse validateGameDrawPolicy(
            @Valid @RequestBody GameDrawPolicyRequest request) {
        return gameDrawPolicyService.validate(request);
    }

    @PostMapping("/game-policy/draw/versions")
    @PreAuthorize("hasAuthority('GAME_POLICY_MANAGE')")
    public ResponseEntity<GameDrawPolicyVersionResponse> createGameDrawPolicy(
            @AuthenticationPrincipal BingoUserPrincipal principal,
            @Valid @RequestBody GameDrawPolicyRequest request,
            @RequestHeader("Idempotency-Key") String idempotencyKey) {
        IdempotentResult<GameDrawPolicyVersionResponse> result =
                gameDrawPolicyService.createDraft(principal, request, idempotencyKey);
        return ResponseEntity.status(result.statusCode()).body(result.body());
    }

    @PostMapping("/game-policy/draw/versions/{version}/activate")
    @PreAuthorize("hasAuthority('GAME_POLICY_MANAGE')")
    public ResponseEntity<GameDrawPolicyVersionResponse> activateGameDrawPolicy(
            @AuthenticationPrincipal BingoUserPrincipal principal,
            @PathVariable long version,
            @RequestHeader("Idempotency-Key") String idempotencyKey) {
        IdempotentResult<GameDrawPolicyVersionResponse> result =
                gameDrawPolicyService.activate(principal, version, idempotencyKey);
        return ResponseEntity.status(result.statusCode()).body(result.body());
    }

    @GetMapping("/game-policy/private-games")
    @PreAuthorize("hasAuthority('GAME_POLICY_MANAGE')")
    public PrivateGamePolicyResponse privateGamePolicy() {
        return privateGamePolicy.current();
    }

    @GetMapping("/game-policy/private-games/history")
    @PreAuthorize("hasAuthority('GAME_POLICY_MANAGE')")
    public PageResponse<PrivateGamePolicyItemResponse> privateGamePolicyHistory(
            @PageableDefault(size = 20) Pageable pageable) {
        return PageResponse.from(privateGamePolicy.history(pageable));
    }

    @PostMapping("/game-policy/private-games/policies")
    @PreAuthorize("hasAuthority('GAME_POLICY_MANAGE')")
    public ResponseEntity<PrivateGamePolicyItemResponse> createPrivateGamePolicyDraft(
            @AuthenticationPrincipal BingoUserPrincipal principal,
            @Valid @RequestBody PrivateGamePolicyDraftRequest request,
            @RequestHeader("Idempotency-Key") String idempotencyKey) {
        IdempotentResult<PrivateGamePolicyItemResponse> result =
                privateGamePolicy.createDraft(principal, request, idempotencyKey);
        return ResponseEntity.status(result.statusCode()).body(result.body());
    }

    @PostMapping("/game-policy/private-games/policies/{policyId}/activate")
    @PreAuthorize("hasAuthority('GAME_POLICY_MANAGE')")
    public ResponseEntity<PrivateGamePolicyItemResponse> activatePrivateGamePolicy(
            @AuthenticationPrincipal BingoUserPrincipal principal,
            @PathVariable long policyId,
            @Valid @RequestBody PrivateGamePolicyTransitionRequest request,
            @RequestHeader("Idempotency-Key") String idempotencyKey) {
        IdempotentResult<PrivateGamePolicyItemResponse> result =
                privateGamePolicy.activate(principal, policyId, request, idempotencyKey);
        return ResponseEntity.status(result.statusCode()).body(result.body());
    }

    @PostMapping("/game-policy/private-games/policies/{policyId}/deactivate")
    @PreAuthorize("hasAuthority('GAME_POLICY_MANAGE')")
    public ResponseEntity<PrivateGamePolicyItemResponse> deactivatePrivateGamePolicy(
            @AuthenticationPrincipal BingoUserPrincipal principal,
            @PathVariable long policyId,
            @Valid @RequestBody PrivateGamePolicyTransitionRequest request,
            @RequestHeader("Idempotency-Key") String idempotencyKey) {
        IdempotentResult<PrivateGamePolicyItemResponse> result =
                privateGamePolicy.deactivate(principal, policyId, request, idempotencyKey);
        return ResponseEntity.status(result.statusCode()).body(result.body());
    }

    @GetMapping("/rooms")
    @PreAuthorize("hasAuthority('GAME_ROOM_MANAGE')")
    public PageResponse<BingoRoomResponse> rooms(@RequestParam(required = false) String query,
            @RequestParam(required = false) Boolean active, @PageableDefault(size = 20) Pageable pageable) {
        return PageResponse.from(bingoGameService.listAdminRooms(query, active, pageable));
    }

    @GetMapping("/rooms/{id}")
    @PreAuthorize("hasAuthority('GAME_ROOM_MANAGE')")
    public BingoRoomResponse room(@PathVariable Long id) {
        return bingoGameService.getRoom(id);
    }

    @PostMapping("/rooms")
    @PreAuthorize("hasAuthority('GAME_ROOM_MANAGE')")
    public BingoRoomResponse createRoom(@AuthenticationPrincipal BingoUserPrincipal principal,
            @Valid @RequestBody BingoRoomRequest request) {
        return bingoGameService.createRoomForAdmin(principal, request);
    }

    @PutMapping("/rooms/{id}")
    @PreAuthorize("hasAuthority('GAME_ROOM_MANAGE')")
    public BingoRoomResponse updateRoom(@PathVariable Long id, @AuthenticationPrincipal BingoUserPrincipal principal,
            @Valid @RequestBody BingoRoomRequest request) {
        return bingoGameService.updateRoomForAdmin(principal, id, request);
    }

    @GetMapping("/sessions/{id}")
    @PreAuthorize("hasAuthority('GAME_SESSION_VIEW')")
    public GameSessionResponse session(@PathVariable Long id) {
        return bingoGameService.getSession(id);
    }

    @GetMapping("/sessions/{id}/winners")
    @PreAuthorize("hasAuthority('GAME_SESSION_VIEW')")
    public List<SessionWinnerResponse> sessionWinners(@PathVariable Long id) {
        return bingoGameService.getSessionWinners(id);
    }

    @GetMapping("/tickets/{id}")
    @PreAuthorize("hasAuthority('GAME_TICKET_VIEW')")
    public TicketResponse ticket(@PathVariable Long id) {
        return bingoGameService.getAdminTicket(id);
    }

    @PostMapping("/rooms/{id}/sessions")
    @PreAuthorize("hasAuthority('GAME_SESSION_CREATE')")
    public ResponseEntity<GameSessionResponse> createSession(@PathVariable Long id, @AuthenticationPrincipal BingoUserPrincipal principal,
            @Valid @RequestBody GameSessionRequest request, @RequestHeader("Idempotency-Key") String idempotencyKey) {
        IdempotentResult<GameSessionResponse> result = bingoGameService.createSessionForAdmin(principal, id, request, idempotencyKey);
        return ResponseEntity.status(result.statusCode()).body(result.body());
    }

    @PutMapping("/sessions/{id}")
    @PreAuthorize("hasAuthority('GAME_SESSION_UPDATE')")
    public ResponseEntity<GameSessionResponse> updateSession(@PathVariable Long id, @AuthenticationPrincipal BingoUserPrincipal principal,
            @Valid @RequestBody GameSessionUpdateRequest request, @RequestHeader("Idempotency-Key") String idempotencyKey) {
        IdempotentResult<GameSessionResponse> result = bingoGameService.updateSessionForAdmin(principal, id, request, idempotencyKey);
        return ResponseEntity.status(result.statusCode()).body(result.body());
    }

    @PutMapping("/sessions/{id}/state")
    @PreAuthorize("hasAnyAuthority('GAME_SESSION_UPDATE','GAME_SESSION_START','GAME_SESSION_CANCEL')")
    public ResponseEntity<GameSessionResponse> updateState(@PathVariable Long id, @AuthenticationPrincipal BingoUserPrincipal principal,
            @Valid @RequestBody GameSessionStateUpdateRequest request, @RequestHeader("Idempotency-Key") String idempotencyKey) {
        IdempotentResult<GameSessionResponse> result = bingoGameService.updateSessionStateForAdmin(principal, id, request, idempotencyKey);
        return ResponseEntity.status(result.statusCode()).body(result.body());
    }

    @PostMapping("/sessions/{id}/draws")
    @PreAuthorize("hasAuthority('GAME_SESSION_START')")
    public ResponseEntity<DrawEventResponse> draw(@PathVariable Long id,
            @AuthenticationPrincipal BingoUserPrincipal principal,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            HttpServletRequest request) throws java.io.IOException {
        if (request.getInputStream().read() != -1) {
            throw new BadRequestException("CALLER_SELECTED_DRAW_NOT_ALLOWED",
                    "The server selects the number for every draw; do not include a request body");
        }
        IdempotentResult<DrawEventResponse> result = bingoGameService.triggerAutomaticDraw(id, principal, idempotencyKey);
        return ResponseEntity.status(result.statusCode()).body(result.body());
    }

    @GetMapping("/win-claims")
    @PreAuthorize("hasAuthority('GAME_CLAIM_REVIEW')")
    public PageResponse<WinClaimResponse> winClaims(
            @RequestParam(required = false) String query,
            @RequestParam(required = false) WinClaimStatus status,
            @RequestParam(required = false) BingoPatternType pattern,
            @RequestParam(required = false) Boolean serverValidationPassed,
            @PageableDefault(size = 20, sort = "createdAt", direction = org.springframework.data.domain.Sort.Direction.DESC) Pageable pageable) {
        return PageResponse.from(
                bingoGameService.getAdminWinClaims(query, status, pattern, serverValidationPassed, pageable));
    }

    @GetMapping("/win-claims/{id}")
    @PreAuthorize("hasAuthority('GAME_CLAIM_REVIEW')")
    public WinClaimResponse winClaim(@PathVariable Long id) {
        return bingoGameService.getAdminWinClaim(id);
    }

    @PostMapping("/win-claims/{id}/approve")
    @PreAuthorize("hasAuthority('GAME_CLAIM_APPROVE')")
    public ResponseEntity<WinClaimResponse> approveWinClaim(@PathVariable Long id,
            @AuthenticationPrincipal BingoUserPrincipal principal,
            @Valid @RequestBody WinClaimReviewRequest request,
            @RequestHeader("Idempotency-Key") String idempotencyKey) {
        IdempotentResult<WinClaimResponse> result = bingoGameService.reviewWinClaim(id, principal, request, true,
                idempotencyKey);
        return ResponseEntity.status(result.statusCode()).body(result.body());
    }

    @PostMapping("/win-claims/{id}/reject")
    @PreAuthorize("hasAuthority('GAME_CLAIM_REJECT')")
    public ResponseEntity<WinClaimResponse> rejectWinClaim(@PathVariable Long id,
            @AuthenticationPrincipal BingoUserPrincipal principal,
            @Valid @RequestBody WinClaimReviewRequest request,
            @RequestHeader("Idempotency-Key") String idempotencyKey) {
        IdempotentResult<WinClaimResponse> result = bingoGameService.reviewWinClaim(id, principal, request, false,
                idempotencyKey);
        return ResponseEntity.status(result.statusCode()).body(result.body());
    }

    @GetMapping("/unclaimed-wins")
    @PreAuthorize("hasAuthority('GAME_CLAIM_REVIEW')")
    public List<UnclaimedWinResponse> unclaimedWins() {
        return bingoGameService.getAdminUnclaimedWins();
    }

    @PostMapping("/unclaimed-wins/{ticketId}/{pattern}/expire")
    @PreAuthorize("hasAuthority('GAME_CLAIM_REJECT')")
    public ResponseEntity<PrizeEntitlementResponse> expireUnclaimedWin(@PathVariable Long ticketId,
            @PathVariable BingoPatternType pattern, @AuthenticationPrincipal BingoUserPrincipal principal,
            @Valid @RequestBody WinClaimReviewRequest request,
            @RequestHeader("Idempotency-Key") String idempotencyKey) {
        IdempotentResult<PrizeEntitlementResponse> result = bingoGameService.expireUnclaimedWin(
                ticketId, pattern, principal, request, idempotencyKey);
        return ResponseEntity.status(result.statusCode()).body(result.body());
    }

    @GetMapping("/prize-entitlements/{id}")
    @PreAuthorize("hasAuthority('GAME_CLAIM_REVIEW')")
    public PrizeEntitlementResponse prizeEntitlement(@PathVariable Long id) {
        return bingoGameService.getPrizeEntitlement(id);
    }

    @GetMapping("/prize-entitlements/report")
    @PreAuthorize("hasAuthority('GAME_CLAIM_REVIEW')")
    public PageResponse<PrizeEntitlementResponse> prizeEntitlementReport(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to,
            @RequestParam(required = false) String query,
            @RequestParam(required = false) PrizeEntitlementStatus status,
            @PageableDefault(size = 100) Pageable pageable) {
        ReportRangeValidator.validate(from, to);
        return PageResponse.from(prizeEntitlementRepository
                .searchReport(from, to, normalizeQuery(query), parseNumericQuery(query), status,
                        StableReportPageable.withDefault(pageable, "createdAt"))
                .map(this::toPrizeEntitlementResponse));
    }

    private PrizeEntitlementResponse toPrizeEntitlementResponse(PrizeEntitlement entitlement) {
        return new PrizeEntitlementResponse(
                entitlement.getId(),
                entitlement.getWinClaim().getId(),
                entitlement.getSession().getId(),
                entitlement.getTicket().getId(),
                entitlement.getClaimant().getId(),
                entitlement.getClaimant().getDisplayName(),
                entitlement.getWinClaim().getClaimedPattern(),
                entitlement.getWinClaim().getStatus(),
                entitlement.getSession().getSessionName(),
                entitlement.getTicket().getPublicTicketCode(),
                entitlement.getPrizeType(),
                entitlement.getSettlementPath(),
                entitlement.getStatus(),
                entitlement.getPrizeAmount(),
                entitlement.getCurrency(),
                entitlement.getOperationId(),
                entitlement.getCreatedAt(),
                entitlement.getSettledAt(),
                entitlement.getSettledBy() == null ? null : entitlement.getSettledBy().getId(),
                entitlement.getSettlementReference(),
                entitlement.getSettlementNote(), prizeCreditControl.isEnabled());
    }

    private String normalizeQuery(String query) {
        return query == null || query.isBlank() ? null : query.trim().toLowerCase(Locale.ROOT);
    }

    private Long parseNumericQuery(String query) {
        String normalizedQuery = normalizeQuery(query);
        if (normalizedQuery == null) {
            return null;
        }
        try {
            return Long.valueOf(normalizedQuery);
        } catch (NumberFormatException ignored) {
            return null;
        }
    }
}
