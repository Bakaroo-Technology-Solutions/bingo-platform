package com.bakaroo.bingo.backend.feature.game;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.bakaroo.bingo.backend.feature.game.config.GamePolicyProperties;
import com.bakaroo.bingo.backend.feature.game.controller.AdminGameController;
import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.prepost.PreAuthorize;

class PayoutConfigurationResponseTest {
    @Test
    void reportsBoundRuntimeValueOnlyToAdministrators() throws Exception {
        GamePolicyProperties properties = new GamePolicyProperties(1000, BigDecimal.ZERO, Duration.ofHours(24), true);
        AdminGameController controller = new AdminGameController(null, null, properties);
        assertTrue(controller.payoutConfiguration().payoutsEnabled());

        Method endpoint = AdminGameController.class.getMethod("payoutConfiguration");
        assertEquals("hasRole('ADMIN')", endpoint.getAnnotation(PreAuthorize.class).value());
    }
}
