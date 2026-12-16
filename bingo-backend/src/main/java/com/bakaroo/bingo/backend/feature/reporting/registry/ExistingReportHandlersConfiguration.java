package com.bakaroo.bingo.backend.feature.reporting.registry;

import com.bakaroo.bingo.backend.feature.admin.service.AdminGamePerformanceReportService;
import com.bakaroo.bingo.backend.feature.admin.service.AdminPlayerVerificationService;
import com.bakaroo.bingo.backend.feature.admin.service.AdminReadService;
import com.bakaroo.bingo.backend.feature.game.dto.PrizeEntitlementResponse;
import com.bakaroo.bingo.backend.feature.game.entity.PrizeEntitlement;
import com.bakaroo.bingo.backend.feature.game.entity.PrizeEntitlementStatus;
import com.bakaroo.bingo.backend.feature.game.repository.PrizeEntitlementRepository;
import com.bakaroo.bingo.backend.feature.reporting.api.ReportExecutionRequest;
import com.bakaroo.bingo.backend.common.reporting.StableReportPageable;
import com.bakaroo.bingo.backend.feature.reporting.service.PageReportHandler;
import com.bakaroo.bingo.backend.feature.reporting.service.ReportHandler;
import com.bakaroo.bingo.backend.feature.support.entity.SupportTicketStatus;
import com.bakaroo.bingo.backend.feature.support.service.SupportService;
import com.bakaroo.bingo.backend.feature.user.entity.PlayerVerificationStatus;
import com.bakaroo.bingo.backend.feature.wallet.entity.DepositClaimStatus;
import com.bakaroo.bingo.backend.feature.wallet.service.WalletService;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

@Configuration
public class ExistingReportHandlersConfiguration {
    private static final TypeReference<Map<String, Object>> ROW_TYPE = new TypeReference<>() { };

    @Bean
    public ReportHandler supportTicketActivityHandler(SupportService support, ObjectMapper mapper) {
        return new PageReportHandler<>("support-ticket-activity", request ->
                support.reportTickets(request.from(), request.to(), filter(request, "query"),
                        enumFilter(request, "status", SupportTicketStatus.class), pageable(request, "support-ticket-activity")), mapper);
    }

    @Bean
    public ReportHandler adminAuditActivityHandler(AdminReadService adminRead, ObjectMapper mapper) {
        return new PageReportHandler<>("admin-audit-activity", request ->
                adminRead.auditActivityReport(request.from(), request.to(), filter(request, "query"), pageable(request, "admin-audit-activity")), mapper);
    }

    @Bean
    public ReportHandler playerVerificationActivityHandler(AdminPlayerVerificationService verification,
            ObjectMapper mapper) {
        return new PageReportHandler<>("player-verification-activity", request ->
                verification.report(request.from(), request.to(), filter(request, "query"),
                        enumFilter(request, "status", PlayerVerificationStatus.class), pageable(request, "player-verification-activity")), mapper);
    }

    @Bean
    public ReportHandler depositReviewActivityHandler(WalletService wallet, ObjectMapper mapper) {
        return new PageReportHandler<>("deposit-review-activity", request ->
                wallet.depositReport(request.from(), request.to(), filter(request, "query"),
                        enumFilter(request, "status", DepositClaimStatus.class), pageable(request, "deposit-review-activity")), mapper);
    }

    @Bean
    public ReportHandler prizeCreditActivityHandler(PrizeEntitlementRepository entitlements, ObjectMapper mapper) {
        return new PageReportHandler<>("prize-credit-activity", request ->
                entitlements.searchReport(request.from(), request.to(), normalize(filter(request, "query")),
                        numericFilter(filter(request, "query")),
                        enumFilter(request, "status", PrizeEntitlementStatus.class), pageable(request, "prize-credit-activity"))
                        .map(ExistingReportHandlersConfiguration::toPrizeResponse), mapper);
    }

    @Bean
    public ReportHandler gameFinancialPerformanceHandler(AdminGamePerformanceReportService performance,
            ObjectMapper mapper) {
        return new ReportHandler() {
            @Override
            public String reportId() {
                return "game-financial-performance";
            }

            @Override
            public ReportPage execute(ReportExecutionRequest request) {
                var response = performance.report(request.from(), request.to(), filter(request, "query"),
                        filter(request, "currency"), enumFilter(request, "state",
                                com.bakaroo.bingo.backend.feature.game.entity.GameSessionState.class), pageable(request, "game-financial-performance"));
                List<Map<String, Object>> rows = response.content().stream()
                        .map(row -> mapper.convertValue(row, ROW_TYPE)).toList();
                return new ReportPage(rows, response.totalElements(), Map.of(
                        "rowCount", response.totalElements(), "currencyTotals", response.currencyTotals()));
            }
        };
    }

    private static Pageable pageable(ReportExecutionRequest request, String reportId) {
        int page = request.page() == null ? 0 : request.page();
        int size = request.pageSize() == null ? 50 : request.pageSize();
        String defaultField = switch (reportId) {
            case "support-ticket-activity" -> "createdAt";
            case "admin-audit-activity" -> "createdAt";
            case "game-financial-performance" -> "startedAt";
            case "player-verification-activity" -> "reviewedAt";
            case "deposit-review-activity" -> "submittedAt";
            case "prize-credit-activity" -> "createdAt";
            default -> "id";
        };
        Pageable pageable = PageRequest.of(page, size);
        if (request.sortBy() != null && !request.sortBy().isBlank()) {
            Sort.Direction direction = Sort.Direction.fromString(
                    request.sortDirection() == null ? "ASC" : request.sortDirection());
            pageable = PageRequest.of(page, size, Sort.by(direction, request.sortBy()));
        }
        return StableReportPageable.withDefault(pageable, defaultField);
    }

    private static String filter(ReportExecutionRequest request, String key) {
        String value = request.filters().get(key);
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static String normalize(String value) {
        return value == null ? null : value.toLowerCase(Locale.ROOT);
    }

    private static Long numericFilter(String value) {
        if (value == null) return null;
        try {
            return Long.valueOf(value);
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private static <E extends Enum<E>> E enumFilter(ReportExecutionRequest request, String key, Class<E> type) {
        String value = filter(request, key);
        return value == null ? null : Enum.valueOf(type, value.toUpperCase(Locale.ROOT));
    }

    private static PrizeEntitlementResponse toPrizeResponse(PrizeEntitlement entitlement) {
        return new PrizeEntitlementResponse(entitlement.getId(), entitlement.getWinClaim().getId(),
                entitlement.getSession().getId(), entitlement.getTicket().getId(), entitlement.getClaimant().getId(),
                entitlement.getClaimant().getDisplayName(), entitlement.getWinClaim().getClaimedPattern(),
                entitlement.getWinClaim().getStatus(), entitlement.getSession().getSessionName(),
                entitlement.getTicket().getPublicTicketCode(), entitlement.getPrizeType(),
                entitlement.getSettlementPath(), entitlement.getStatus(), entitlement.getPrizeAmount(),
                entitlement.getCurrency(), entitlement.getOperationId(), entitlement.getCreatedAt(),
                entitlement.getSettledAt(), entitlement.getSettledBy() == null ? null : entitlement.getSettledBy().getId(),
                entitlement.getSettlementReference(), entitlement.getSettlementNote(), true);
    }
}
