package com.bakaroo.bingo.backend.feature.admin.service;

import com.bakaroo.bingo.backend.feature.admin.dto.ScheduledProcessItemResponse;
import com.bakaroo.bingo.backend.feature.admin.dto.ScheduledProcessesResponse;
import com.bakaroo.bingo.backend.feature.admin.dto.AutomaticClaimSweepMetricsResponse;
import com.bakaroo.bingo.backend.feature.admin.dto.AutomaticClaimSessionFailureResponse;
import com.bakaroo.bingo.backend.feature.game.service.AutomaticClaimSweepFailureStore;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.springframework.boot.convert.DurationStyle;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
public class ScheduledProcessMonitoringService {
    private final ScheduledProcessHealthRegistry health;
    private final ScheduledProcessControlService controls;
    private final JdbcTemplate jdbc;
    private final Environment environment;
    private final AutomaticClaimSweepFailureStore claimSweepFailures;

    public ScheduledProcessMonitoringService(ScheduledProcessHealthRegistry health,
            ScheduledProcessControlService controls, JdbcTemplate jdbc, Environment environment,
            AutomaticClaimSweepFailureStore claimSweepFailures) {
        this.health = health;
        this.controls = controls;
        this.jdbc = jdbc;
        this.environment = environment;
        this.claimSweepFailures = claimSweepFailures;
        registerProcesses();
    }

    public ScheduledProcessesResponse get() {
        Instant now = Instant.now();
        ScheduledProcessControlServiceView control = controlView();
        List<ScheduledProcessItemResponse> items = new ArrayList<>();
        for (ScheduledProcessHealthRegistry.ProcessDefinition definition : health.definitions()) {
            ScheduledProcessHealthRegistry.Heartbeat heartbeat = health.heartbeat(definition.id());
            boolean enabled = definition.enabled();
            if (ScheduledProcessControlService.REPORT_ARTIFACT_CLEANUP.equals(definition.id())) {
                enabled = enabled && control.enabled();
            }
            Instant nextExpectedAt = nextExpected(definition, heartbeat);
            String status = status(definition, enabled, heartbeat, nextExpectedAt, now);
            items.add(new ScheduledProcessItemResponse(
                    definition.id(), definition.name(), enabled,
                    definition.adminControllable() && definition.enabled(), status,
                    definition.intervalMillis(), nextExpectedAt, heartbeat.startedAt(), heartbeat.completedAt(),
                    heartbeat.lastSucceededAt(), heartbeat.lastFailedAt(), heartbeat.lastFailure(),
                    heartbeat.durationMillis(), heartbeat.recordsProcessed(), backlog(definition.id()),
                    heartbeat.consecutiveFailures(),
                    ScheduledProcessControlService.REPORT_ARTIFACT_CLEANUP.equals(definition.id())
                            ? control.updatedByUserId() : null,
                    ScheduledProcessControlService.REPORT_ARTIFACT_CLEANUP.equals(definition.id())
                            ? control.updatedAt() : null,
                    ScheduledProcessControlService.REPORT_ARTIFACT_CLEANUP.equals(definition.id())
                            ? control.reason() : null,
                    ScheduledProcessHealthRegistry.AUTOMATIC_CLAIM_SWEEP.equals(definition.id())
                            ? automaticClaimSweep(enabled) : null));
        }
        return new ScheduledProcessesResponse(now, List.copyOf(items));
    }

    private AutomaticClaimSweepMetricsResponse automaticClaimSweep(boolean enabled) {
        ScheduledProcessHealthRegistry.AutomaticClaimSweepSnapshot recent = health.automaticClaimSweep();
        AutomaticClaimSweepFailureStore.Snapshot persisted = claimSweepFailures.snapshot();
        String status;
        if (!enabled) {
            status = "DISABLED";
        } else if (persisted.persistentFailures() > 0 || persisted.incompleteClosedSweeps() > 0) {
            status = "FAILED";
        } else if (recent.failedSessionEvaluations() > 0) {
            status = recent.successfulSessionEvaluations() == 0 ? "FAILED" : "DEGRADED";
        } else if (persisted.failedSessions() > 0) {
            status = "DEGRADED";
        } else if (recent.lastSuccessfulProcessingAt() == null) {
            status = "NOT_STARTED";
        } else {
            status = "HEALTHY";
        }
        Instant observedAt = Instant.now();
        List<AutomaticClaimSessionFailureResponse> details = persisted.failedSessionDetails().stream()
                .map(failure -> new AutomaticClaimSessionFailureResponse(
                        failure.sessionId(), failure.consecutiveFailures(), failure.firstFailedAt(),
                        failure.lastFailedAt(), failure.lastDrawSequence(),
                        failure.eligibleClaimsAwaitingCreation(), failure.errorCode(),
                        failure.description(), failure.durationMillis()))
                .toList();
        return new AutomaticClaimSweepMetricsResponse(
                status,
                recent.sessionsEvaluated(),
                recent.successfulSessionEvaluations(),
                recent.failedSessionEvaluations(),
                recent.claimsCreated(),
                recent.ticketsEvaluated(),
                persisted.eligibleClaimsAwaitingCreation(),
                persisted.incompleteClosedSweeps(),
                persisted.oldestOutstandingAt(),
                persisted.oldestOutstandingAt() == null ? null
                        : Math.max(0, Duration.between(persisted.oldestOutstandingAt(), observedAt).toMillis()),
                recent.lastSuccessfulProcessingAt(),
                recent.lastSuccessfulProcessingAt() == null ? null
                        : Math.max(0, Duration.between(recent.lastSuccessfulProcessingAt(), observedAt).toMillis()),
                recent.completedAt() == null ? null : recent.durationMillis(),
                recent.lastEvaluatedDrawSequence(),
                persisted.pendingHistoricalRecoveries(),
                persisted.failedSessions(),
                persisted.persistentFailures(),
                details);
    }

    private void registerProcesses() {
        Instant registeredAt = Instant.now();
        boolean scheduling = enabled("spring.task.scheduling.enabled", true);
        boolean gameJobs = scheduling && enabled("app.jobs.enabled", true);
        boolean notifications = scheduling && enabled("app.notifications.scheduled-dispatch-enabled", true);
        boolean reports = scheduling && enabled("app.reporting.schedules-enabled", true);
        boolean gatewayMatching = scheduling && enabled("app.payment-gateway.matching-recovery-enabled", true);
        boolean gatewayReconciliation = scheduling
                && enabled("app.payment-gateway.financial-reconciliation-enabled", true);
        register("game-draw-sweep", "Scheduled game starts and automatic draws",
                "app.jobs.live-draw-sweep-delay", 1_000, "app.jobs.live-draw-sweep-initial-delay", 0,
                gameJobs, false, registeredAt);
        register(ScheduledProcessHealthRegistry.AUTOMATIC_CLAIM_SWEEP,
                "Automatic winning claim processing and historical recovery",
                "app.jobs.automatic-claim-sweep-delay", 1_000,
                "app.jobs.automatic-claim-sweep-initial-delay", 1_000, gameJobs, false, registeredAt);
        register("overdue-win-sweep", "Overdue unclaimed-win and stuck-session report",
                "app.jobs.unclaimed-win-report-delay", 300_000,
                "app.jobs.unclaimed-win-report-initial-delay", 0, gameJobs, false, registeredAt);
        register("notification-outbox-dispatch", "Notification outbox event dispatch",
                "app.notifications.poll-delay", 1_000, "app.notifications.initial-delay", 1_000,
                notifications, false, registeredAt);
        register("notification-delivery-dispatch", "Notification channel delivery",
                "app.notifications.delivery-poll-delay", 1_000,
                "app.notifications.delivery-initial-delay", 1_500, notifications, false, registeredAt);
        register("game-reminder-dispatch", "Game reminder materialization and delivery",
                "app.notifications.game-reminder-poll-delay", 30_000,
                "app.notifications.game-reminder-initial-delay", 15_000, notifications, false, registeredAt);
        register("scheduled-report-dispatch", "Scheduled report generation and recovery",
                "app.reporting.poll-delay", 5_000, "app.reporting.initial-delay", 5_000,
                reports, false, registeredAt);
        register("payment-gateway-matching-recovery", "Gateway event matching and retry recovery",
                "app.payment-gateway.matching-poll-delay", 5_000,
                "app.payment-gateway.matching-initial-delay", 5_000, gatewayMatching, false, registeredAt);
        register("payment-gateway-daily-reconciliation", "Provider, deposit, wallet and ledger reconciliation",
                "app.payment-gateway.financial-reconciliation-delay", 86_400_000,
                "app.payment-gateway.financial-reconciliation-initial-delay", 30_000,
                gatewayReconciliation, false, registeredAt);
        register("report-artifact-cleanup", "Expired scheduled report artifact cleanup",
                "app.reporting.cleanup-delay", 3_600_000, "app.reporting.cleanup-delay", 3_600_000,
                reports, true, registeredAt);
        register("notification-operational-metrics", "Notification queue and worker metrics refresh",
                "app.notifications.metrics-poll-delay", 15_000, null, 0,
                scheduling, false, registeredAt);
    }

    private void register(String id, String name, String intervalKey, long defaultInterval,
            String initialKey, long defaultInitial, boolean enabled, boolean adminControllable,
            Instant registeredAt) {
        long interval = configuredMillis(intervalKey, defaultInterval);
        long initial = initialKey == null ? defaultInitial : configuredMillis(initialKey, defaultInitial);
        if (interval < 100 || interval > Duration.ofDays(1).toMillis()
                || initial < 0 || initial > Duration.ofDays(1).toMillis()) {
            throw new IllegalStateException("Scheduled process interval is outside the supported range: " + id);
        }
        health.register(new ScheduledProcessHealthRegistry.ProcessDefinition(
                id, name, interval, initial, enabled, adminControllable, registeredAt));
    }

    private long configuredMillis(String key, long fallback) {
        String value = environment.getProperty(key);
        return value == null || value.isBlank() ? fallback : DurationStyle.detectAndParse(value).toMillis();
    }

    private boolean enabled(String key, boolean fallback) {
        return environment.getProperty(key, Boolean.class, fallback);
    }

    private Instant nextExpected(ScheduledProcessHealthRegistry.ProcessDefinition definition,
            ScheduledProcessHealthRegistry.Heartbeat heartbeat) {
        if (heartbeat.startedAt() != null
                && (heartbeat.completedAt() == null || heartbeat.startedAt().isAfter(heartbeat.completedAt()))) {
            return heartbeat.startedAt().plusMillis(definition.intervalMillis());
        }
        Instant anchor = heartbeat.completedAt() == null ? definition.registeredAt() : heartbeat.completedAt();
        long delay = heartbeat.completedAt() == null ? definition.initialDelayMillis() : definition.intervalMillis();
        return anchor.plusMillis(delay);
    }

    private String status(ScheduledProcessHealthRegistry.ProcessDefinition definition, boolean enabled,
            ScheduledProcessHealthRegistry.Heartbeat heartbeat,
            Instant nextExpectedAt, Instant now) {
        if (!enabled) return "DISABLED";
        if (heartbeat.startedAt() != null
                && (heartbeat.completedAt() == null || heartbeat.startedAt().isAfter(heartbeat.completedAt()))) {
            return "RUNNING";
        }
        if (heartbeat.lastFailedAt() != null
                && (heartbeat.lastSucceededAt() == null || heartbeat.lastFailedAt().isAfter(heartbeat.lastSucceededAt()))) {
            if (ScheduledProcessHealthRegistry.AUTOMATIC_CLAIM_SESSION_FAILURES.equals(heartbeat.lastFailure())
                    || heartbeat.lastFailure() != null && heartbeat.lastFailure().startsWith("DEGRADED:")) {
                return "DEGRADED";
            }
            return "FAILED";
        }
        if (heartbeat.completedAt() == null) {
            return now.isAfter(nextExpectedAt.plusSeconds(5)) ? "OVERDUE" : "WAITING";
        }
        return now.isAfter(nextExpectedAt.plusMillis(definitionGraceMillis(definition)))
                ? "STALE" : "HEALTHY";
    }

    private long definitionGraceMillis(ScheduledProcessHealthRegistry.ProcessDefinition definition) {
        return Math.max(5_000, Math.min(60_000, definition.intervalMillis() / 2));
    }

    private Long backlog(String id) {
        return switch (id) {
            case "game-draw-sweep" -> count("""
                    select count(*) from bingo_sessions s
                    left join (
                        select session_id,max(sequence_no) sequence_no,max(drawn_at) drawn_at
                        from bingo_draw_events group by session_id
                    ) d on d.session_id=s.id
                    where (s.state='OPEN' and s.scheduled_start_at<=utc_timestamp(6))
                       or (s.state in ('STARTED','DRAWING') and s.ended_at is null and
                           timestampadd(second,case
                               when s.periodic_pause_enabled and d.sequence_no is not null
                                    and mod(d.sequence_no,s.calls_between_pauses)=0
                               then s.periodic_pause_interval_seconds else s.draw_interval_seconds end,
                               coalesce(d.drawn_at,s.started_at))<=utc_timestamp(6))
                    """);
            case "overdue-win-sweep" -> count("""
                    select count(*) from bingo_sessions
                    where state='CLOSED' and ended_at is not null and claim_window_seconds is not null
                      and timestampadd(second,claim_window_seconds,ended_at)<=utc_timestamp(6)
                    """);
            case "notification-outbox-dispatch" -> count("""
                    select count(*) from notification_events where
                    (status in ('PENDING','FAILED') and available_at<=utc_timestamp(6))
                    or (status='PROCESSING' and locked_until<=utc_timestamp(6))
                    """);
            case "notification-delivery-dispatch" -> count("""
                    select count(*) from notification_deliveries
                    where status in ('PENDING','DEFERRED','RETRYING')
                    """);
            case "game-reminder-dispatch" -> count("""
                    select count(*) from game_notification_schedules
                    where status in ('PENDING','PROCESSING') and scheduled_at<=utc_timestamp(6)
                    """);
            case "scheduled-report-dispatch" -> count("""
                    select count(*) from scheduled_report_executions
                    where status in ('PENDING','RUNNING')
                    """);
            case "payment-gateway-matching-recovery" -> count("""
                    select count(*) from payment_gateway_matching_outbox
                    where status in ('PENDING','RETRY')
                    """);
            case "payment-gateway-daily-reconciliation" -> count("""
                    select
                      (select count(*) from payment_gateway_events where matching_status='UNMATCHED')
                      + (select count(*) from payment_gateway_exceptions where status='OPEN')
                      + (select count(*) from deposit_payment_claim_conflicts where status='OPEN')
                    """);
            case "report-artifact-cleanup" -> count("""
                    select count(*) from scheduled_report_executions
                    where status='COMPLETED' and file_expires_at<=utc_timestamp(6)
                    """);
            default -> null;
        };
    }

    private Long count(String sql) {
        return jdbc.queryForObject(sql, Long.class);
    }

    private ScheduledProcessControlServiceView controlView() {
        var current = controls.current();
        return new ScheduledProcessControlServiceView(current.enabled(), current.updatedByUserId(),
                current.updatedAt(), current.reason());
    }

    private record ScheduledProcessControlServiceView(boolean enabled, Long updatedByUserId,
            Instant updatedAt, String reason) { }
}
