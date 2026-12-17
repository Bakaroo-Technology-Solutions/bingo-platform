package com.bakaroo.bingo.backend.feature.reporting.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.bakaroo.bingo.backend.common.exception.NotFoundException;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.TestingAuthenticationToken;

class ReportRegistryTest {
    private final ReportRegistry registry = new ReportRegistry(new ReportingDefinitionsConfiguration());

    @Test
    void returnsOnlyReportsAllowedForCurrentRole() {
        var admin = new TestingAuthenticationToken("admin", "ignored", "ROLE_ADMIN");
        var support = new TestingAuthenticationToken("support", "ignored", "ROLE_SUPPORT");

        assertEquals(8, registry.visibleTo(admin).size());
        assertEquals(4, registry.visibleTo(support).size());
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
        assertEquals(true, registry.getVisible("deposit-review-activity", support).executable());
        assertEquals("currency", registry.getVisible("game-financial-performance", admin).columns().stream()
                .filter(column -> column.key().equals("netTicketSales")).findFirst().orElseThrow().currencyField());
        assertEquals(com.bakaroo.bingo.backend.feature.game.entity.GameSessionState.values().length,
                session.filters().stream().filter(filter -> filter.key().equals("state")).findFirst()
                        .orElseThrow().allowedValues().size());
    }

    @Test
    void hidesUnauthorizedMetadataAsNotFound() {
        var support = new TestingAuthenticationToken("support", "ignored", "ROLE_SUPPORT");

        assertThrows(NotFoundException.class, () -> registry.getVisible("admin-audit-activity", support));
    }

    @Test
    void reportingControllerRequiresBackendAdminOrSupportAuthorization() {
        var annotation = com.bakaroo.bingo.backend.feature.reporting.api.ReportingController.class
                .getAnnotation(org.springframework.security.access.prepost.PreAuthorize.class);
        assertEquals("hasAnyRole('ADMIN','SUPPORT')", annotation.value());
    }
}
