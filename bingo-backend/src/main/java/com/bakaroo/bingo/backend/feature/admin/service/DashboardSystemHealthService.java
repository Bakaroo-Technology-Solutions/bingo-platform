package com.bakaroo.bingo.backend.feature.admin.service;

import com.bakaroo.bingo.backend.common.exception.NotFoundException;
import com.bakaroo.bingo.backend.feature.accounting.service.FinancialLedgerQueryService;
import com.bakaroo.bingo.backend.feature.admin.dto.DashboardSystemHealthCategory;
import com.bakaroo.bingo.backend.feature.admin.dto.DashboardSystemHealthIndicator;
import com.bakaroo.bingo.backend.feature.admin.dto.DashboardSystemHealthResponse;
import com.bakaroo.bingo.backend.feature.game.service.ScheduledSessionStartPolicyService;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.convert.DurationStyle;
import org.springframework.boot.health.actuate.endpoint.HealthDescriptor;
import org.springframework.boot.health.actuate.endpoint.HealthEndpoint;
import org.springframework.core.env.Environment;
import org.springframework.data.domain.PageRequest;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.ResultSetExtractor;
import org.springframework.stereotype.Service;

@Service
public class DashboardSystemHealthService {
    private static final Logger log = LoggerFactory.getLogger(DashboardSystemHealthService.class);
    private static final Duration DRAW_PACE_GRACE_MULTIPLIER = Duration.ofSeconds(3);
    private static final Duration CLAIM_SWEEP_STALE_MULTIPLIER = Duration.ofSeconds(3);
    private static final Duration FAILED_OPERATION_WINDOW = Duration.ofHours(24);
    private final HealthEndpoint healthEndpoint;
    private final JdbcTemplate jdbc;
    private final FinancialLedgerQueryService ledger;
    private final ScheduledSessionStartPolicyService startPolicy;
    private final ScheduledProcessHealthRegistry processHealth;
    private final Environment environment;

    public DashboardSystemHealthService(HealthEndpoint healthEndpoint, JdbcTemplate jdbc,
            FinancialLedgerQueryService ledger, ScheduledSessionStartPolicyService startPolicy,
            ScheduledProcessHealthRegistry processHealth, Environment environment) {
        this.healthEndpoint = healthEndpoint;
        this.jdbc = jdbc;
        this.ledger = ledger;
        this.startPolicy = startPolicy;
        this.processHealth = processHealth;
        this.environment = environment;
    }

    public DashboardSystemHealthResponse get() {
        Instant now = Instant.now();
        HealthDescriptor apiHealth = healthEndpoint.health();
        HealthDescriptor databaseHealth = healthEndpoint.healthForPath("db");
        DashboardSystemHealthIndicator api = serviceIndicator(
                "BACKEND_API", apiHealth, now, null);
        DashboardSystemHealthIndicator database = serviceIndicator(
                "DATABASE", databaseHealth, now, null);
        boolean databaseAvailable = database.category() == DashboardSystemHealthCategory.HEALTHY;
        boolean gameJobsEnabled = enabled("app.jobs.enabled") && enabled("spring.task.scheduling.enabled");
        boolean reportSchedulesEnabled = enabled("app.reporting.schedules-enabled")
                && enabled("spring.task.scheduling.enabled");

        List<DashboardSystemHealthIndicator> indicators = new ArrayList<>();
        indicators.add(api);
        indicators.add(database);
        indicators.add(gameDrawScheduler(now, gameJobsEnabled));
        indicators.add(gameReminderScheduler(now, enabled("app.notifications.scheduled-dispatch-enabled")
                && enabled("spring.task.scheduling.enabled")));
        indicators.add(scheduledProcessFailures(now));
        if (databaseAvailable) {
            int databaseIndicatorStart = indicators.size();
            try {
                addDatabaseIndicators(indicators, now, gameJobsEnabled, reportSchedulesEnabled);
            } catch (DataAccessException failure) {
                log.warn("Dashboard health aggregation query failed; marking database metrics unknown.", failure);
                indicators.subList(databaseIndicatorStart, indicators.size()).clear();
                indicators.set(1, unknown("DATABASE", "AGGREGATION_QUERY_FAILED", now, null));
                addDatabaseUnknownIndicators(indicators, now, gameJobsEnabled, reportSchedulesEnabled);
            }
        } else {
            addDatabaseUnknownIndicators(indicators, now, gameJobsEnabled, reportSchedulesEnabled);
        }
        return new DashboardSystemHealthResponse(now, List.copyOf(indicators));
    }

    private void addDatabaseIndicators(List<DashboardSystemHealthIndicator> indicators, Instant now,
            boolean gameJobsEnabled, boolean reportSchedulesEnabled) {
        if (gameJobsEnabled) {
            try {
                int graceMinutes = startPolicy.gracePeriodMinutes();
                Observation overdueSessions = observation("""
                        select count(*) as item_count, min(scheduled_start_at) as observed_at
                        from bingo_sessions
                        where state='OPEN' and scheduled_start_at < ?
                        """, Timestamp.from(now.minus(Duration.ofMinutes(graceMinutes))));
                indicators.add(countIndicator("OVERDUE_SESSIONS", overdueSessions, now,
                        DashboardSystemHealthCategory.WARNING, "/sessions?status=OPEN"));
                Observation stalledSessions = observation("""
                        select count(*) as item_count,
                               min(coalesce(last_draw.drawn_at, s.started_at)) as observed_at
                        from bingo_sessions s
                        left join bingo_draw_events last_draw on last_draw.session_id=s.id
                            and last_draw.sequence_no=(
                                select max(d.sequence_no) from bingo_draw_events d where d.session_id=s.id
                            )
                        where s.state in ('STARTED','DRAWING') and s.ended_at is null
                          and timestampadd(second, ? * (
                              s.draw_interval_seconds + case
                                  when s.periodic_pause_enabled and last_draw.sequence_no is not null
                                       and mod(last_draw.sequence_no, s.calls_between_pauses)=0
                                  then s.periodic_pause_interval_seconds - s.draw_interval_seconds
                                  else 0
                              end
                          ), coalesce(last_draw.drawn_at, s.started_at)) < ?
                        """, DRAW_PACE_GRACE_MULTIPLIER.toSeconds(), Timestamp.from(now));
                indicators.add(countIndicator("STALLED_LIVE_SESSIONS", stalledSessions, now,
                        DashboardSystemHealthCategory.CRITICAL, "/sessions"));
            } catch (NotFoundException missingPolicy) {
                indicators.add(unknown("OVERDUE_SESSIONS", "POLICY_NOT_INITIALIZED", now, "/sessions?status=OPEN"));
                indicators.add(unknown("STALLED_LIVE_SESSIONS", "POLICY_NOT_INITIALIZED", now, "/sessions"));
            }
        } else {
            indicators.add(unknown("OVERDUE_SESSIONS", "DISABLED", now, "/sessions?status=OPEN"));
            indicators.add(unknown("STALLED_LIVE_SESSIONS", "DISABLED", now, "/sessions"));
        }

        if (reportSchedulesEnabled) {
            Observation failedOperations = observation("""
                    select count(*) as item_count, max(completed_at) as observed_at
                    from scheduled_report_executions
                    where execution_source='SCHEDULED' and status='FAILED' and completed_at>=?
                    """, Timestamp.from(now.minus(FAILED_OPERATION_WINDOW)));
            indicators.add(countIndicator("FAILED_SCHEDULED_OPERATIONS", failedOperations, now,
                    DashboardSystemHealthCategory.WARNING, "/reports/scheduled"));
        } else {
            indicators.add(unknown("FAILED_SCHEDULED_OPERATIONS", "DISABLED", now, "/reports/scheduled"));
        }

        addOverdueWinIndicator(indicators, now, gameJobsEnabled);
        if (gameJobsEnabled) {
            ClaimFailureObservation claimFailures = jdbc.query("""
                    select count(*) as failed_sessions,
                           sum(case when consecutive_failures >= 3 then 1 else 0 end) as persistent_failures,
                           min(first_failed_at) as oldest_failure
                    from bingo_automatic_claim_sweep_failures where resolved_at is null
                    """, (ResultSetExtractor<ClaimFailureObservation>) rs -> {
                if (!rs.next()) return new ClaimFailureObservation(0, 0, null);
                Timestamp oldest = rs.getTimestamp("oldest_failure");
                return new ClaimFailureObservation(rs.getLong("failed_sessions"),
                        rs.getLong("persistent_failures"), oldest == null ? null : oldest.toInstant());
            });
            long count = claimFailures.persistentFailures() > 0
                    ? claimFailures.persistentFailures() : claimFailures.failedSessions();
            indicators.add(new DashboardSystemHealthIndicator("AUTOMATIC_CLAIM_FAILURES",
                    claimFailures.persistentFailures() > 0 ? DashboardSystemHealthCategory.CRITICAL
                            : claimFailures.failedSessions() > 0 ? DashboardSystemHealthCategory.WARNING
                                    : DashboardSystemHealthCategory.HEALTHY,
                    claimFailures.persistentFailures() > 0 ? "PERSISTENT_FAILURES"
                            : claimFailures.failedSessions() > 0 ? "OUTSTANDING_FAILURES" : "HEALTHY",
                    count, claimFailures.oldestFailure() == null ? now : claimFailures.oldestFailure(),
                    "/scheduled-processes"));
        } else {
            indicators.add(unknown("AUTOMATIC_CLAIM_FAILURES", "DISABLED", now, "/scheduled-processes"));
        }
        Observation pendingSettlements = observation("""
                select count(*) as item_count, min(created_at) as observed_at
                from bingo_prize_entitlements where status='PENDING'
                """);
        indicators.add(countIndicator("DELAYED_PRIZE_SETTLEMENTS", pendingSettlements, now,
                DashboardSystemHealthCategory.WARNING, "/reports?report=prize-credit-activity"));
        long integrityExceptions = ledger.unbalancedJournals(null, PageRequest.of(0, 1)).getTotalElements();
        indicators.add(countIndicator("FINANCIAL_RECONCILIATION", new Observation(integrityExceptions, now),
                now, DashboardSystemHealthCategory.CRITICAL,
                "/finance/ledger?tab=journal-integrity&currency=ALL"));
        long walletDiscrepancies = ledger.walletReconciliationExceptionCount();
        indicators.add(countIndicator("WALLET_LEDGER_RECONCILIATION", new Observation(walletDiscrepancies, now),
                now, DashboardSystemHealthCategory.CRITICAL,
                "/finance/ledger?tab=wallet-reconciliation&currency=ALL"));
        indicators.add(unknown("SOURCE_JOURNAL_COMPLETENESS", "CHECK_ON_DEMAND", null,
                "/finance/ledger?source-check=run"));
        addNotificationIndicator(indicators, now);
    }

    private void addDatabaseUnknownIndicators(List<DashboardSystemHealthIndicator> indicators, Instant now,
            boolean gameJobsEnabled, boolean reportSchedulesEnabled) {
        indicators.add(unknown("OVERDUE_SESSIONS", gameJobsEnabled ? "DATABASE_UNAVAILABLE" : "DISABLED",
                now, "/sessions?status=OPEN"));
        indicators.add(unknown("STALLED_LIVE_SESSIONS", gameJobsEnabled ? "DATABASE_UNAVAILABLE" : "DISABLED",
                now, "/sessions"));
        indicators.add(unknown("FAILED_SCHEDULED_OPERATIONS",
                reportSchedulesEnabled ? "DATABASE_UNAVAILABLE" : "DISABLED", now, "/reports/scheduled"));
        addOverdueWinIndicator(indicators, now, gameJobsEnabled);
        indicators.add(unknown("AUTOMATIC_CLAIM_FAILURES",
                gameJobsEnabled ? "DATABASE_UNAVAILABLE" : "DISABLED", now, "/scheduled-processes"));
        indicators.add(unknown("DELAYED_PRIZE_SETTLEMENTS", "DATABASE_UNAVAILABLE", now,
                "/reports?report=prize-credit-activity"));
        indicators.add(unknown("FINANCIAL_RECONCILIATION", "DATABASE_UNAVAILABLE", now,
                "/finance/ledger?tab=journal-integrity&currency=ALL"));
        indicators.add(unknown("WALLET_LEDGER_RECONCILIATION", "DATABASE_UNAVAILABLE", now,
                "/finance/ledger?tab=wallet-reconciliation&currency=ALL"));
        indicators.add(unknown("SOURCE_JOURNAL_COMPLETENESS", "DATABASE_UNAVAILABLE", now,
                "/finance/ledger?source-check=run"));
        indicators.add(unknown("NOTIFICATION_BACKLOG", "DATABASE_UNAVAILABLE", now, "/notifications"));
        indicators.add(unknown("FAILED_NOTIFICATIONS", "DATABASE_UNAVAILABLE", now, "/notifications"));
    }

    private void addOverdueWinIndicator(List<DashboardSystemHealthIndicator> indicators, Instant now,
            boolean gameJobsEnabled) {
        if (!gameJobsEnabled) {
            indicators.add(unknown("OVERDUE_WIN_CLAIMS", "DISABLED", now, "/claims"));
            return;
        }
        ScheduledProcessHealthRegistry.OverdueWinSnapshot snapshot = processHealth.overdueWins();
        if (snapshot == null) {
            indicators.add(unknown("OVERDUE_WIN_CLAIMS", "WAITING_FOR_FIRST_RUN", null, "/claims"));
            return;
        }
        Duration staleAfter = configuredDelay("app.jobs.unclaimed-win-report-delay", 300_000L)
                .multipliedBy(CLAIM_SWEEP_STALE_MULTIPLIER.toSeconds());
        if (snapshot.observedAt().plus(staleAfter).isBefore(now)) {
            indicators.add(unknown("OVERDUE_WIN_CLAIMS", "STALE", snapshot.observedAt(), "/claims"));
            return;
        }
        indicators.add(new DashboardSystemHealthIndicator("OVERDUE_WIN_CLAIMS",
                snapshot.overdueWins() > 0 ? DashboardSystemHealthCategory.WARNING
                        : DashboardSystemHealthCategory.HEALTHY,
                null, (long) snapshot.overdueWins(), snapshot.observedAt(), "/claims"));
    }

    private void addNotificationIndicator(List<DashboardSystemHealthIndicator> indicators, Instant now) {
        NotificationObservation notification = jdbc.query("""
                select
                    (select count(*) from notification_events
                        where status='PENDING' or (status='FAILED' and processing_claim_count<6))
                        + (select count(*) from notification_deliveries
                            where status in ('PENDING','DEFERRED','RETRYING')) as backlog,
                    (select count(*) from notification_events
                        where status='FAILED' and processing_claim_count>=6)
                        + (select count(*) from notification_deliveries where status='FAILED') as failures
                """, (ResultSetExtractor<NotificationObservation>) rs -> {
                    if (!rs.next()) return new NotificationObservation(0, 0);
                    return new NotificationObservation(rs.getLong("backlog"), rs.getLong("failures"));
                });
        indicators.add(new DashboardSystemHealthIndicator("NOTIFICATION_BACKLOG",
                notification.backlog() > 0 ? DashboardSystemHealthCategory.WARNING
                        : DashboardSystemHealthCategory.HEALTHY,
                notification.backlog() > 0 ? "QUEUED" : "EMPTY",
                notification.backlog(), now, "/notifications"));
        indicators.add(new DashboardSystemHealthIndicator("FAILED_NOTIFICATIONS",
                notification.failures() > 0 ? DashboardSystemHealthCategory.WARNING
                        : DashboardSystemHealthCategory.HEALTHY,
                notification.failures() > 0 ? "FAILED" : "NONE",
                notification.failures(), now, "/notifications"));
    }

    private DashboardSystemHealthIndicator scheduledProcessFailures(Instant now) {
        List<ScheduledProcessHealthRegistry.Heartbeat> failures = processHealth.definitions().stream()
                .filter(ScheduledProcessHealthRegistry.ProcessDefinition::enabled)
                .map(definition -> processHealth.heartbeat(definition.id()))
                .filter(heartbeat -> heartbeat.consecutiveFailures() > 0)
                .toList();
        Instant lastFailedAt = failures.stream()
                .map(ScheduledProcessHealthRegistry.Heartbeat::lastFailedAt)
                .filter(java.util.Objects::nonNull)
                .max(Instant::compareTo)
                .orElse(null);
        return new DashboardSystemHealthIndicator("SCHEDULED_PROCESS_FAILURES",
                failures.isEmpty() ? DashboardSystemHealthCategory.HEALTHY
                        : DashboardSystemHealthCategory.WARNING,
                failures.isEmpty() ? "HEALTHY" : "FAILED",
                (long) failures.size(), lastFailedAt == null ? now : lastFailedAt,
                "/scheduled-processes");
    }

    private DashboardSystemHealthIndicator gameDrawScheduler(Instant now, boolean enabled) {
        if (!enabled) return unknown("GAME_DRAW_SCHEDULER", "DISABLED", now, "/sessions");
        ScheduledProcessHealthRegistry.Heartbeat heartbeat =
                processHealth.heartbeat(ScheduledProcessHealthRegistry.GAME_DRAW_SWEEP);
        if (heartbeat.completedAt() == null) {
            String state = heartbeat.startedAt() == null ? "WAITING_FOR_FIRST_RUN" : "RUNNING";
            return unknown("GAME_DRAW_SCHEDULER", state, heartbeat.startedAt(), "/sessions");
        }
        if (heartbeat.consecutiveFailures() > 0) {
            DashboardSystemHealthCategory category = heartbeat.consecutiveFailures() >= 3
                    ? DashboardSystemHealthCategory.CRITICAL : DashboardSystemHealthCategory.WARNING;
            return new DashboardSystemHealthIndicator("GAME_DRAW_SCHEDULER", category, "FAILED",
                    (long) heartbeat.consecutiveFailures(), heartbeat.completedAt(), "/sessions");
        }
        Duration staleAfter = configuredDelay("app.jobs.live-draw-sweep-delay", 1_000L)
                .multipliedBy(5).plusSeconds(5);
        if (heartbeat.completedAt().plus(staleAfter).isBefore(now)) {
            return new DashboardSystemHealthIndicator("GAME_DRAW_SCHEDULER",
                    DashboardSystemHealthCategory.CRITICAL, "STALE", null, heartbeat.completedAt(), "/sessions");
        }
        if (heartbeat.startedAt() != null && heartbeat.startedAt().isAfter(heartbeat.completedAt())) {
            return new DashboardSystemHealthIndicator("GAME_DRAW_SCHEDULER",
                    DashboardSystemHealthCategory.WARNING, "RUNNING", null, heartbeat.startedAt(), "/sessions");
        }
        return new DashboardSystemHealthIndicator("GAME_DRAW_SCHEDULER",
                DashboardSystemHealthCategory.HEALTHY, "ENABLED", null, heartbeat.completedAt(), "/sessions");
    }

    private DashboardSystemHealthIndicator gameReminderScheduler(Instant now, boolean enabled) {
        if (!enabled) return unknown("GAME_REMINDER_SCHEDULER", "DISABLED", now, "/game-reminders");
        ScheduledProcessHealthRegistry.Heartbeat heartbeat = processHealth.heartbeat("game-reminder-dispatch");
        if (heartbeat.completedAt() == null) {
            String state = heartbeat.startedAt() == null ? "WAITING_FOR_FIRST_RUN" : "RUNNING";
            return unknown("GAME_REMINDER_SCHEDULER", state, heartbeat.startedAt(), "/game-reminders");
        }
        if (heartbeat.consecutiveFailures() > 0) {
            DashboardSystemHealthCategory category = heartbeat.consecutiveFailures() >= 3
                    ? DashboardSystemHealthCategory.CRITICAL : DashboardSystemHealthCategory.WARNING;
            return new DashboardSystemHealthIndicator("GAME_REMINDER_SCHEDULER", category, "FAILED",
                    (long) heartbeat.consecutiveFailures(), heartbeat.completedAt(), "/game-reminders");
        }
        Duration staleAfter = configuredDelay("app.notifications.game-reminder-poll-delay", 30_000L)
                .multipliedBy(5).plusSeconds(5);
        if (heartbeat.completedAt().plus(staleAfter).isBefore(now)) {
            return new DashboardSystemHealthIndicator("GAME_REMINDER_SCHEDULER",
                    DashboardSystemHealthCategory.CRITICAL, "STALE", null, heartbeat.completedAt(), "/game-reminders");
        }
        return new DashboardSystemHealthIndicator("GAME_REMINDER_SCHEDULER",
                DashboardSystemHealthCategory.HEALTHY, "ENABLED", null, heartbeat.completedAt(), "/game-reminders");
    }

    private Observation observation(String sql, Object... args) {
        return jdbc.query(sql, (ResultSetExtractor<Observation>) rs -> {
            if (!rs.next()) return new Observation(0, null);
            Timestamp timestamp = rs.getTimestamp("observed_at");
            return new Observation(rs.getLong("item_count"), timestamp == null ? null : timestamp.toInstant());
        }, args);
    }

    private DashboardSystemHealthIndicator countIndicator(String id, Observation observation, Instant now,
            DashboardSystemHealthCategory alertCategory, String href) {
        return new DashboardSystemHealthIndicator(id,
                observation.count() > 0 ? alertCategory : DashboardSystemHealthCategory.HEALTHY,
                null, observation.count(), observation.observedAt() == null ? now : observation.observedAt(), href);
    }

    private DashboardSystemHealthIndicator serviceIndicator(String id, HealthDescriptor health, Instant now,
            String href) {
        String state = health == null || health.getStatus() == null ? "UNKNOWN" : health.getStatus().getCode();
        DashboardSystemHealthCategory category = switch (state) {
            case "UP" -> DashboardSystemHealthCategory.HEALTHY;
            case "DOWN", "OUT_OF_SERVICE" -> DashboardSystemHealthCategory.CRITICAL;
            default -> DashboardSystemHealthCategory.UNKNOWN;
        };
        return new DashboardSystemHealthIndicator(id, category, state, null, now, href);
    }

    private DashboardSystemHealthIndicator unknown(String id, String state, Instant observedAt, String href) {
        return new DashboardSystemHealthIndicator(id, DashboardSystemHealthCategory.UNKNOWN, state, null,
                observedAt, href);
    }

    private boolean enabled(String property) {
        return environment.getProperty(property, Boolean.class, true);
    }

    private Duration configuredDelay(String property, long defaultMillis) {
        String configured = environment.getProperty(property, Long.toString(defaultMillis));
        return DurationStyle.detectAndParse(configured, ChronoUnit.MILLIS);
    }

    private record Observation(long count, Instant observedAt) { }
    private record NotificationObservation(long backlog, long failures) { }
    private record ClaimFailureObservation(long failedSessions, long persistentFailures, Instant oldestFailure) { }
}
