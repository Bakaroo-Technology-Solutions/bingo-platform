package com.bakaroo.bingo.backend.feature.reporting.registry;

import com.bakaroo.bingo.backend.feature.auth.permission.StaffPermission;
import com.bakaroo.bingo.backend.feature.reporting.model.ReportCategory;
import com.bakaroo.bingo.backend.feature.reporting.model.ReportColumnDefinition;
import com.bakaroo.bingo.backend.feature.reporting.model.ReportDataType;
import com.bakaroo.bingo.backend.feature.reporting.model.ReportDefinition;
import com.bakaroo.bingo.backend.feature.reporting.model.ReportFilterDefinition;
import com.bakaroo.bingo.backend.feature.reporting.model.ReportMetricDefinition;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class ReportingDefinitionsConfiguration {
    @Bean
    public List<ReportDefinition> reportDefinitions() {
        return List.of(
                definition("support-ticket-activity", "Support ticket activity", "Support queue activity and outcomes.",
                        ReportCategory.SUPPORT, "/api/v1/admin/support/tickets/report",
                        Set.of(StaffPermission.REPORT_VIEW, StaffPermission.SUPPORT_TICKET_VIEW), true,
                        columns("id", "ticketNumber", "requesterUserId", "subject", "category", "priority", "status",
                                "assignedToUserId", "linkedEntityType", "linkedEntityId", "createdAt", "updatedAt"),
                        filters("support-ticket-activity", "query", "status"), Set.of("createdAt"),
                        Set.of("createdAt", "updatedAt", "status", "priority"), Set.of()),
                definition("admin-audit-activity", "Admin audit activity", "Recorded administrative actions.",
                        ReportCategory.SECURITY, "/api/v1/admin/reports/audit-activity",
                        Set.of(StaffPermission.REPORT_VIEW, StaffPermission.ADMIN_AUDIT_VIEW), true,
                        columns("id", "actorUserId", "actorDisplayName", "action", "targetType", "targetId", "reason",
                                "operationId", "createdAt"),
                        filters("admin-audit-activity", "query"), Set.of("createdAt"),
                        Set.of("createdAt", "action"), Set.of()),
                definition("game-session-activity", "Game session activity", "Session lifecycle and participation.",
                        ReportCategory.GAMES, "/api/v1/admin/reports/sessions",
                        Set.of(StaffPermission.REPORT_VIEW, StaffPermission.GAME_SESSION_VIEW), true,
                        columns("id", "roomId", "roomName", "sessionName", "state", "scheduledStartAt",
                                "ticketSalesCutoffAt", "startedAt", "endedAt", "ticketPrice", "prizePercentage",
                                "currency", "sessionCapacity", "ticketCount", "drawCount", "payoutsEnabled",
                                "winClaimCount", "supportTicketCount", "configuredPrizes", "version"),
                        filters("game-session-activity", "query", "state"), Set.of("scheduledStartAt"),
                        Set.of("state", "scheduledStartAt", "id"), Set.of()),
                definition("game-financial-performance", "Game financial performance",
                        "Operational ticket, refund, settled prize and retention-threshold summary.",
                        ReportCategory.FINANCE, "/api/v1/admin/reports/game-performance",
                        Set.of(StaffPermission.REPORT_VIEW, StaffPermission.FINANCE_LEDGER_VIEW), true,
                        columns("sessionId", "roomName", "sessionName", "state", "startedAt", "currency",
                                "netTicketCount", "netTicketSales", "settledPrizes", "requiredPlatformRetention"),
                        filters("game-financial-performance", "query", "state", "currency"), Set.of("startedAt"),
                        Set.of("startedAt", "currency", "id"), Set.of()),
                definition("player-verification-activity", "Player verification activity", "Recorded verification reviews.",
                        ReportCategory.PLAYERS, "/api/v1/admin/player-verifications/report",
                        Set.of(StaffPermission.REPORT_VIEW, StaffPermission.PLAYER_VIEW), true,
                        columns("playerId", "reviewerUserId", "status", "reason", "reviewedAt"),
                        filters("player-verification-activity", "query", "status"), Set.of("reviewedAt"), Set.of("status", "reviewedAt"), Set.of()),
                definition("deposit-review-activity", "Deposit review activity", "Deposit review workflow activity.",
                        ReportCategory.PAYMENTS, "/api/v1/admin/deposits/report",
                        Set.of(StaffPermission.REPORT_VIEW, StaffPermission.FINANCE_DEPOSIT_VIEW), true,
                        columns("id", "playerId", "status", "submittedCashAmount", "calculatedCreditAmount",
                                "currency", "submittedAt", "verifiedAt", "reviewedAt"),
                        filters("deposit-review-activity", "query", "status"), Set.of("submittedAt"),
                        Set.of("submittedAt", "status"), Set.of()),
                definition("prize-credit-activity", "Prize credit activity", "Prize entitlement and settlement activity.",
                        ReportCategory.PRIZES, "/api/v1/admin/prize-entitlements/report",
                        Set.of(StaffPermission.REPORT_VIEW, StaffPermission.GAME_CLAIM_REVIEW), true,
                        columns("id", "winClaimId", "sessionId", "ticketId", "claimantId", "claimantDisplayName",
                                "claimedPattern", "claimStatus", "sessionName", "publicTicketCode", "prizeType",
                                "settlementPath", "status", "prizeAmount", "currency", "operationId", "createdAt",
                                "settledAt", "settledBy", "settlementReference", "settlementNote", "payoutsEnabled"),
                        filters("prize-credit-activity", "query", "status"), Set.of("createdAt"),
                        Set.of("status", "currency", "createdAt"), Set.of()),
                definition("financial-journal-integrity", "Financial journal integrity exceptions",
                        "Line-less and unbalanced posted ledger journals. Read-only diagnostic; it does not assess source completeness.",
                        ReportCategory.FINANCE, "/api/v1/admin/finance/ledger/integrity/unbalanced-journals",
                        Set.of(StaffPermission.REPORT_VIEW, StaffPermission.FINANCE_LEDGER_VIEW), false,
                        columns("journalId", "sourceType", "sourceId", "eventType", "operationId",
                                "currency", "synthetic", "postedAt", "lineCount", "totalDebits",
                                "totalCredits", "difference", "exceptionReason"),
                        filters("financial-journal-integrity", "currency"), Set.of("postedAt"),
                        Set.of("postedAt", "currency", "exceptionReason"), Set.of("currency", "exceptionReason")));
    }

    private static ReportDefinition definition(
            String id, String name, String description, ReportCategory category, String legacyEndpoint,
            Set<StaffPermission> requiredPermissions, boolean executable, List<ReportColumnDefinition> columns,
            List<ReportFilterDefinition> filters, Set<String> dateFields, Set<String> sortable, Set<String> groupable) {
        Set<String> sensitive = columns.stream().filter(ReportColumnDefinition::sensitive)
                .map(ReportColumnDefinition::key).collect(java.util.stream.Collectors.toUnmodifiableSet());
        return new ReportDefinition(id, name, description, category, columns, filters, dateFields,
                List.of(new ReportMetricDefinition("rowCount", "Rows", "Number of records in the result page.",
                        ReportDataType.INTEGER)),
                Set.of("TABLE"), sortable, groupable, executable ? Set.of("CSV", "XLSX", "PDF", "PRINT") : Set.of(),
                requiredPermissions, sensitive,
                drillDown(id), legacyEndpoint, executable, 366, 100, Duration.ofSeconds(30));
    }

    private static List<ReportColumnDefinition> columns(String... keys) {
        boolean hasCurrency = java.util.Arrays.asList(keys).contains("currency");
        return java.util.Arrays.stream(keys).map(key -> {
            ReportDataType type = inferType(key);
            String currencyField = hasCurrency && isMoneyField(key) ? "currency" : null;
            String format = switch (type) {
                case DATE_TIME -> "ISO_8601_INSTANT";
                case CURRENCY -> "ISO_4217";
                case DECIMAL -> currencyField == null ? "DECIMAL" : "DECIMAL_2";
                default -> null;
            };
            return new ReportColumnDefinition(key, humanize(key), type, format, isSensitive(key), currencyField);
        }).toList();
    }

    private static List<ReportFilterDefinition> filters(String reportId, String... keys) {
        return java.util.Arrays.stream(keys).map(key -> new ReportFilterDefinition(
                key, humanize(key), "state".equals(key) || "status".equals(key)
                        ? ReportDataType.ENUM : ReportDataType.STRING,
                false, allowedValues(reportId, key))).toList();
    }

    private static List<String> allowedValues(String reportId, String key) {
        if ("state".equals(key) && Set.of("game-session-activity", "game-financial-performance").contains(reportId)) {
            return enumNames(com.bakaroo.bingo.backend.feature.game.entity.GameSessionState.values());
        }
        if (!"status".equals(key)) return List.of();
        return switch (reportId) {
            case "support-ticket-activity" -> enumNames(com.bakaroo.bingo.backend.feature.support.entity.SupportTicketStatus.values());
            case "player-verification-activity" -> enumNames(com.bakaroo.bingo.backend.feature.user.entity.PlayerVerificationStatus.values());
            case "deposit-review-activity" -> enumNames(com.bakaroo.bingo.backend.feature.wallet.entity.DepositClaimStatus.values());
            case "prize-credit-activity" -> enumNames(com.bakaroo.bingo.backend.feature.game.entity.PrizeEntitlementStatus.values());
            default -> List.of();
        };
    }

    private static List<String> enumNames(Enum<?>[] values) {
        return java.util.Arrays.stream(values).map(Enum::name).toList();
    }

    private static ReportDataType inferType(String key) {
        if ("configuredPrizes".equals(key)) return ReportDataType.JSON;
        if ("currency".equals(key)) return ReportDataType.CURRENCY;
        if ("currency".equals(key)) return ReportDataType.CURRENCY;
        if (key.startsWith("payoutsEnabled") || "synthetic".equals(key)) return ReportDataType.BOOLEAN;
        if (key.endsWith("At")) return ReportDataType.DATE_TIME;
        if (key.endsWith("Id") || key.endsWith("Count")) return ReportDataType.INTEGER;
        if (key.toLowerCase().contains("amount") || key.toLowerCase().contains("sales")
                || key.toLowerCase().contains("prize") || key.toLowerCase().contains("price")
                || key.toLowerCase().contains("retention")) return ReportDataType.DECIMAL;
        if (Set.of("state", "status", "prizeType", "claimStatus", "settlementPath", "category", "priority")
                .contains(key)) return ReportDataType.ENUM;
        return ReportDataType.STRING;
    }

    private static boolean isSensitive(String key) {
        String normalized = key.toLowerCase();
        return normalized.contains("player") || normalized.contains("actor") || normalized.contains("requester")
                || normalized.contains("claimant") || normalized.contains("assignedto") || normalized.contains("settledby")
                || normalized.contains("reference") || normalized.contains("note") || normalized.contains("subject")
                || "reason".equals(key) || "targetId".equals(key) || "publicTicketCode".equals(key)
                || "linkedEntityId".equals(key) || "linkedEntityType".equals(key);
    }

    private static boolean isMoneyField(String key) {
        String normalized = key.toLowerCase();
        return normalized.contains("amount") || normalized.contains("sales") || normalized.contains("price")
                || normalized.contains("retention") || "settledPrizes".equals(key);
    }

    private static String drillDown(String reportId) {
        return switch (reportId) {
            case "support-ticket-activity" -> "/api/v1/admin/support/tickets/{ticketId}";
            case "admin-audit-activity" -> "/api/v1/admin/audit-logs/{auditLogId}";
            case "game-session-activity", "game-financial-performance" -> "/api/v1/admin/sessions/{sessionId}";
            case "player-verification-activity" -> "/api/v1/admin/players/{playerId}/verification/reviews";
            case "deposit-review-activity" -> "/api/v1/admin/deposits/{depositId}";
            case "prize-credit-activity" -> "/api/v1/admin/prize-entitlements/{entitlementId}";
            default -> null;
        };
    }

    private static String humanize(String value) {
        return value.replaceAll("([a-z])([A-Z])", "$1 $2").replaceAll("^.", String.valueOf(value.charAt(0)).toUpperCase());
    }
}
