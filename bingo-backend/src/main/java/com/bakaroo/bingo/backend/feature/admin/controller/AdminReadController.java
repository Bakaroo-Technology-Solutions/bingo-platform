package com.bakaroo.bingo.backend.feature.admin.controller;

import com.bakaroo.bingo.backend.common.api.PageResponse;
import com.bakaroo.bingo.backend.common.exception.BadRequestException;
import com.bakaroo.bingo.backend.common.validation.ReportRangeValidator;
import com.bakaroo.bingo.backend.feature.admin.dto.*;
import com.bakaroo.bingo.backend.feature.admin.service.AdminReadService;
import com.bakaroo.bingo.backend.feature.user.entity.AccountStatus;
import com.bakaroo.bingo.backend.feature.game.entity.GameSessionState;
import com.bakaroo.bingo.backend.feature.audit.dto.AuditLogDetailResponse;
import com.bakaroo.bingo.backend.feature.auth.service.BingoUserPrincipal;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.format.annotation.DateTimeFormat;
import java.time.Instant;
import java.util.List;

@RestController
@RequestMapping("/api/v1/admin")
@PreAuthorize("denyAll()")
public class AdminReadController {

    private final AdminReadService adminReadService;

    public AdminReadController(AdminReadService adminReadService) {
        this.adminReadService = adminReadService;
    }

    @GetMapping("/dashboard/metrics")
    @PreAuthorize("hasAuthority('DASHBOARD_VIEW')")
    public AdminDashboardMetricsResponse metrics(@AuthenticationPrincipal BingoUserPrincipal principal) {
        return adminReadService.dashboardMetrics(principal == null ? java.util.Set.of()
                : principal.getEffectivePermissions());
    }

    @GetMapping("/dashboard/trends")
    @PreAuthorize("hasAuthority('DASHBOARD_VIEW')")
    public AdminDashboardTrendsResponse trends(@RequestParam(defaultValue = "14") int days) {
        if (days < 7 || days > 90) {
            throw new com.bakaroo.bingo.backend.common.exception.BadRequestException(
                    "INVALID_TREND_RANGE", "Dashboard trend range must be between 7 and 90 days");
        }
        return adminReadService.dashboardTrends(days);
    }

    @GetMapping("/players")
    @PreAuthorize("hasAuthority('PLAYER_VIEW')")
    public PageResponse<AdminPlayerSummaryResponse> players(@RequestParam(required = false) String query,
            @RequestParam(required = false) AccountStatus status,
            @PageableDefault(size = 20) Pageable pageable) {
        return PageResponse.from(adminReadService.searchPlayers(query, status, pageable));
    }

    @GetMapping("/players/{playerId}")
    @PreAuthorize("hasAuthority('PLAYER_VIEW')")
    public AdminPlayerDetailResponse player(@PathVariable Long playerId) {
        return adminReadService.playerDetail(playerId);
    }

    @GetMapping("/sessions")
    @PreAuthorize("hasAuthority('GAME_SESSION_VIEW')")
    public PageResponse<AdminSessionSummaryResponse> sessions(@RequestParam(required = false) String query,
            @RequestParam(required = false) GameSessionState state,
            @RequestParam(required = false) Long roomId,
            @RequestParam(required = false) Boolean upcoming,
            @PageableDefault(size = 20) Pageable pageable) {
        return PageResponse.from(adminReadService.sessions(query, state, roomId, upcoming, pageable));
    }

    @GetMapping("/sessions/live")
    @PreAuthorize("hasAuthority('GAME_SESSION_VIEW')")
    public java.util.List<AdminSessionSummaryResponse> liveSessions() {
        return adminReadService.liveSessions();
    }

    @GetMapping("/audit-logs")
    @PreAuthorize("hasAuthority('ADMIN_AUDIT_VIEW')")
    public PageResponse<AdminAuditLogSummaryResponse> auditLogs(
            @RequestParam(required = false) String query,
            @RequestParam(required = false) Long actorUserId,
            @RequestParam(required = false) Long auditLogId,
            @RequestParam(required = false) String action,
            @RequestParam(required = false) String targetType,
            @RequestParam(required = false) Long targetId,
            @RequestParam(required = false) String operationId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to,
            @PageableDefault(size = 20) Pageable pageable) {
        if (from != null && to != null && !from.isBefore(to)) {
            throw new BadRequestException("INVALID_AUDIT_DATE_RANGE", "Audit search start must be before its end");
        }
        return PageResponse.from(adminReadService.searchAuditLogs(
                query, actorUserId, auditLogId, action, targetType, targetId, operationId, from, to, pageable));
    }

    @GetMapping("/reports/audit-activity")
    @PreAuthorize("hasAuthority('ADMIN_AUDIT_VIEW')")
    public PageResponse<AdminAuditLogSummaryResponse> auditActivityReport(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to,
            @RequestParam(required = false) String query,
            @PageableDefault(size = 100) Pageable pageable) {
        ReportRangeValidator.validate(from, to);
        return PageResponse.from(adminReadService.auditActivityReport(from, to, query, pageable));
    }

    @GetMapping("/reports/sessions")
    @PreAuthorize("hasAuthority('REPORT_VIEW')")
    public PageResponse<AdminSessionSummaryResponse> sessionsReport(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to,
            @RequestParam(required = false) String query,
            @RequestParam(required = false) GameSessionState state,
            @PageableDefault(size = 100) Pageable pageable) {
        ReportRangeValidator.validate(from, to);
        return PageResponse.from(adminReadService.sessionsReport(from, to, query, state, pageable));
    }

    @GetMapping("/audit-logs/{auditLogId}")
    @PreAuthorize("hasAuthority('ADMIN_AUDIT_VIEW')")
    public AuditLogDetailResponse auditLog(@PathVariable Long auditLogId) {
        return adminReadService.auditLogDetail(auditLogId);
    }

    @GetMapping("/review-queue")
    @PreAuthorize("hasAuthority('SUPPORT_TICKET_VIEW')")
    public PageResponse<AdminReviewQueueItemResponse> reviewQueue(@PageableDefault(size = 20) Pageable pageable) {
        return PageResponse.from(adminReadService.reviewQueue(pageable));
    }
}
