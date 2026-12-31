package com.bakaroo.bingo.backend.config.performance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;

class PerformanceTargetControllerTest {

    @Test
    void reportsTheQaProfileForTheVerifiedPerformanceTarget() {
        var guard = mock(PerformanceDatabaseGuard.class);
        when(guard.requireVerifiedIdentity()).thenReturn(new PerformanceDatabaseGuard.TargetIdentity(
                "bingo_perf_run", "bingo_perf_runner@localhost", 3306,
                "01234567-89ab-cdef-0123-456789abcdef", 10, 20));
        String secret = "a".repeat(32);
        var controller = new PerformanceTargetController(guard, secret);

        assertThat(controller.identity(secret).profile()).isEqualTo("qa");
    }

    @Test
    void acceptsOnlyAFullLengthExactGuardToken() {
        String secret = "test-only-performance-guard-token-32+";
        assertThat(PerformanceTargetController.matchesGuardToken(secret, secret)).isTrue();
        assertThat(PerformanceTargetController.matchesGuardToken(secret, secret + "x")).isFalse();
        assertThat(PerformanceTargetController.matchesGuardToken("short", "short")).isFalse();
        assertThat(PerformanceTargetController.matchesGuardToken(secret, null)).isFalse();
    }
}
