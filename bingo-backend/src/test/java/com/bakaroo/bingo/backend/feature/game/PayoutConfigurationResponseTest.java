package com.bakaroo.bingo.backend.feature.game;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.Mockito.when;

import com.bakaroo.bingo.backend.feature.game.config.GamePolicyProperties;
import com.bakaroo.bingo.backend.feature.game.controller.AdminGameController;
import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.jdbc.core.JdbcTemplate;

class PayoutConfigurationResponseTest {
    @Test
    void reportsDisabledWhenDatabasePolicyServiceIsUnavailableAndRestrictsAccessToAdministrators() throws Exception {
        GamePolicyProperties properties = new GamePolicyProperties(1000, BigDecimal.ZERO, Duration.ofHours(24));
        AdminGameController controller = new AdminGameController(null, null, properties);
        assertFalse(controller.payoutConfiguration().payoutsEnabled());

        Method endpoint = AdminGameController.class.getMethod("payoutConfiguration");
        assertEquals("hasRole('ADMIN')", endpoint.getAnnotation(PreAuthorize.class).value());
    }

    @Test
    void databasePolicyIsTheOnlySettlementGate() {
        JdbcTemplate jdbc = org.mockito.Mockito.mock(JdbcTemplate.class);
        when(jdbc.queryForObject("select enabled from prize_settlement_policy where id=1", Boolean.class)).thenReturn(true);
        var service = new com.bakaroo.bingo.backend.feature.game.service.PrizeSettlementPolicyService(
                jdbc, "prod", null, null, null);
        assertTrue(service.isSettlementEnabled());
    }
}
