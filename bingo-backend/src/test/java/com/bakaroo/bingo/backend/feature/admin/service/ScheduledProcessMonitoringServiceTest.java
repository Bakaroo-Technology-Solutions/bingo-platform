package com.bakaroo.bingo.backend.feature.admin.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.bakaroo.bingo.backend.feature.admin.dto.ScheduledProcessControlResponse;
import com.bakaroo.bingo.backend.feature.game.service.AutomaticClaimSweepFailureStore;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.env.MockEnvironment;

class ScheduledProcessMonitoringServiceTest {
    @Test
    void exposesPersistedRepeatedFailuresAndCycleMetricsForTheAdminDrillDown() {
        ScheduledProcessHealthRegistry health = new ScheduledProcessHealthRegistry();
        ScheduledProcessControlService controls = mock(ScheduledProcessControlService.class);
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        MockEnvironment environment = new MockEnvironment();
        when(controls.current()).thenReturn(new ScheduledProcessControlResponse(
                ScheduledProcessControlService.REPORT_ARTIFACT_CLEANUP, true, 1, null, Instant.now(), "Default"));
        when(jdbc.queryForObject(anyString(), eq(Long.class))).thenReturn(0L);
        var failure = new AutomaticClaimSweepFailureStore.SessionFailure(42, 3,
                Instant.parse("2026-03-01T09:00:00Z"), Instant.parse("2026-03-01T09:59:00Z"),
                24, 1L, "SESSION_PROCESSING_FAILED",
                "Automatic claim processing failed; the session will be retried.", 20);
        var store = mock(AutomaticClaimSweepFailureStore.class);
        when(store.snapshot()).thenReturn(new AutomaticClaimSweepFailureStore.Snapshot(
                1, 1, 1L, failure.firstFailedAt(), 1, 0, java.util.List.of(failure)));
        health.recordAutomaticClaimSweep(4, 3, 1, 2, 10, 1L, 1, 24, 33,
                Instant.now(), Instant.now().minusSeconds(10));
        var service = new ScheduledProcessMonitoringService(health, controls, jdbc, environment, store);

        var draw = service.get().processes().stream()
                .filter(item -> item.id().equals(ScheduledProcessHealthRegistry.AUTOMATIC_CLAIM_SWEEP))
                .findFirst().orElseThrow();

        assertThat(draw.automaticClaimSweep().status()).isEqualTo("FAILED");
        assertThat(draw.automaticClaimSweep().sessionsEvaluated()).isEqualTo(4);
        assertThat(draw.automaticClaimSweep().automaticClaimsCreated()).isEqualTo(2);
        assertThat(draw.automaticClaimSweep().ticketsEvaluated()).isEqualTo(10);
        assertThat(draw.automaticClaimSweep().persistentFailureSessionCount()).isEqualTo(1);
        assertThat(draw.automaticClaimSweep().failedSessions()).singleElement()
                .extracting(item -> item.errorCode()).isEqualTo("SESSION_PROCESSING_FAILED");
    }

    @Test
    void reportsRegisteredJobsAndTheirLiveHeartbeatMetrics() {
        ScheduledProcessHealthRegistry health = new ScheduledProcessHealthRegistry();
        ScheduledProcessControlService controls = mock(ScheduledProcessControlService.class);
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        MockEnvironment environment = new MockEnvironment()
                .withProperty("app.jobs.live-draw-sweep-delay", "PT2S")
                .withProperty("app.jobs.enabled", "false");
        when(controls.current()).thenReturn(new ScheduledProcessControlResponse(
                ScheduledProcessControlService.REPORT_ARTIFACT_CLEANUP, true, 1, null,
                Instant.parse("2026-03-01T00:00:00Z"), "Default"));
        when(jdbc.queryForObject(anyString(), eq(Long.class))).thenReturn(0L);

        var failures = mock(AutomaticClaimSweepFailureStore.class);
        when(failures.snapshot()).thenReturn(new AutomaticClaimSweepFailureStore.Snapshot(
                0, 0, 0L, null, 0, 0, java.util.List.of()));
        var service = new ScheduledProcessMonitoringService(health, controls, jdbc, environment, failures);
        health.started(ScheduledProcessHealthRegistry.GAME_DRAW_SWEEP, Instant.now().minusSeconds(1));
        health.succeeded(ScheduledProcessHealthRegistry.GAME_DRAW_SWEEP, Instant.now(), 3L, 2L);

        var response = service.get();
        var draw = response.processes().stream()
                .filter(item -> item.id().equals(ScheduledProcessHealthRegistry.GAME_DRAW_SWEEP))
                .findFirst().orElseThrow();
        var claims = response.processes().stream()
                .filter(item -> item.id().equals(ScheduledProcessHealthRegistry.AUTOMATIC_CLAIM_SWEEP))
                .findFirst().orElseThrow();

        assertThat(response.processes())
                .extracting(item -> item.id())
                .contains("payment-gateway-matching-recovery", "payment-gateway-daily-reconciliation");
        assertThat(draw.enabled()).isFalse();
        assertThat(draw.status()).isEqualTo("DISABLED");
        assertThat(claims.automaticClaimSweep().status()).isEqualTo("DISABLED");
        assertThat(draw.recordsProcessed()).isEqualTo(3L);
        assertThat(draw.backlog()).isZero();
        assertThat(response.processes().stream()
                .filter(item -> item.id().equals(ScheduledProcessControlService.REPORT_ARTIFACT_CLEANUP))
                .findFirst().orElseThrow().adminControllable()).isTrue();
    }

    @Test
    void rejectsInvalidPollIntervalsAtStartup() {
        MockEnvironment environment = new MockEnvironment()
                .withProperty("app.jobs.live-draw-sweep-delay", "0");

        assertThatThrownBy(() -> new ScheduledProcessMonitoringService(
                new ScheduledProcessHealthRegistry(),
                mock(ScheduledProcessControlService.class),
                mock(JdbcTemplate.class),
                environment,
                mock(AutomaticClaimSweepFailureStore.class)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("game-draw-sweep");
    }
}
