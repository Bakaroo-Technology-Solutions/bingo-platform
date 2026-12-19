package com.bakaroo.bingo.backend.feature.admin.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.bakaroo.bingo.backend.feature.admin.dto.ScheduledProcessControlResponse;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.env.MockEnvironment;

class ScheduledProcessMonitoringServiceTest {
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

        var service = new ScheduledProcessMonitoringService(health, controls, jdbc, environment);
        health.started(ScheduledProcessHealthRegistry.GAME_DRAW_SWEEP, Instant.now().minusSeconds(1));
        health.succeeded(ScheduledProcessHealthRegistry.GAME_DRAW_SWEEP, Instant.now(), 3L, 2L);

        var response = service.get();
        var draw = response.processes().stream()
                .filter(item -> item.id().equals(ScheduledProcessHealthRegistry.GAME_DRAW_SWEEP))
                .findFirst().orElseThrow();

        assertThat(response.processes()).hasSize(9);
        assertThat(draw.enabled()).isFalse();
        assertThat(draw.status()).isEqualTo("DISABLED");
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
                environment))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("game-draw-sweep");
    }
}
