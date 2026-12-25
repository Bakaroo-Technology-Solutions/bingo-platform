package com.bakaroo.bingo.backend.feature.reporting.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.bakaroo.bingo.backend.common.exception.NotFoundException;
import com.bakaroo.bingo.backend.feature.auth.permission.StaffPermission;
import java.util.Arrays;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.TestingAuthenticationToken;

class ReportRegistryTest {
    private final ReportRegistry registry = new ReportRegistry(new ReportingDefinitionsConfiguration());

    @Test
    void returnsOnlyReportsAllowedByEffectivePermissions() {
        var admin = authentication("admin", StaffPermission.values());
        var support = authentication("support", StaffPermission.REPORT_VIEW, StaffPermission.SUPPORT_TICKET_VIEW,
                StaffPermission.GAME_SESSION_VIEW, StaffPermission.PLAYER_VIEW);

        assertEquals(8, registry.visibleTo(admin).size());
        assertEquals(3, registry.visibleTo(support).size());
        assertEquals(1, registry.visibleTo(support).stream()
                .filter(definition -> definition.id().equals("game-session-activity")).count());
        var session = registry.getVisible("game-session-activity", support);
        assertEquals("scheduledStartAt", session.supportedDateFields().iterator().next());
        for (String reportId : java.util.List.of("support-ticket-activity", "admin-audit-activity",
                "game-session-activity", "game-financial-performance", "player-verification-activity",
                "deposit-review-activity", "prize-credit-activity")) {
            assertEquals(true, registry.getVisible(reportId, admin).executable(), reportId);
        }
        assertEquals(true, registry.getVisible("support-ticket-activity", support).executable());
        assertThrows(NotFoundException.class, () -> registry.getVisible("deposit-review-activity", support));
        assertEquals("currency", registry.getVisible("game-financial-performance", admin).columns().stream()
                .filter(column -> column.key().equals("netTicketSales")).findFirst().orElseThrow().currencyField());
        assertEquals(com.bakaroo.bingo.backend.feature.game.entity.GameSessionState.values().length,
                session.filters().stream().filter(filter -> filter.key().equals("state")).findFirst()
                        .orElseThrow().allowedValues().size());
    }

    @Test
    void hidesUnauthorizedMetadataAsNotFound() {
        var support = authentication("support", StaffPermission.REPORT_VIEW, StaffPermission.SUPPORT_TICKET_VIEW);

        assertThrows(NotFoundException.class, () -> registry.getVisible("admin-audit-activity", support));
    }

    @Test
    void reportingControllerRequiresReportViewPermission() throws NoSuchMethodException {
        var annotation = com.bakaroo.bingo.backend.feature.reporting.api.ReportingController.class
                .getMethod("categories", org.springframework.security.core.Authentication.class)
                .getAnnotation(org.springframework.security.access.prepost.PreAuthorize.class);
        assertEquals("hasAnyAuthority('REPORT_VIEW', 'REPORT_SCHEDULE_MANAGE')", annotation.value());
    }

    private static TestingAuthenticationToken authentication(String name, StaffPermission... permissions) {
        String[] authorities = Arrays.stream(permissions).map(Enum::name).toArray(String[]::new);
        return new TestingAuthenticationToken(name, "ignored", authorities);
    }
}
