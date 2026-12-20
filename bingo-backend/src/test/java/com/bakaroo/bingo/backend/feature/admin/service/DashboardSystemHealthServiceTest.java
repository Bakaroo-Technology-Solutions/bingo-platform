package com.bakaroo.bingo.backend.feature.admin.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.bakaroo.bingo.backend.feature.accounting.dto.FinancialLedgerIntegrityItem;
import com.bakaroo.bingo.backend.feature.accounting.service.FinancialLedgerQueryService;
import com.bakaroo.bingo.backend.feature.admin.dto.DashboardSystemHealthCategory;
import com.bakaroo.bingo.backend.feature.admin.dto.DashboardSystemHealthIndicator;
import com.bakaroo.bingo.backend.feature.game.service.ScheduledSessionStartPolicyService;
import java.sql.ResultSet;
import java.sql.Timestamp;
import java.lang.reflect.Constructor;
import java.time.Instant;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.health.actuate.endpoint.HealthDescriptor;
import org.springframework.boot.health.actuate.endpoint.HealthEndpoint;
import org.springframework.boot.health.actuate.endpoint.IndicatedHealthDescriptor;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.Status;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.jdbc.core.ResultSetExtractor;

class DashboardSystemHealthServiceTest {
    private final HealthEndpoint healthEndpoint = mock(HealthEndpoint.class);
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final FinancialLedgerQueryService ledger = mock(FinancialLedgerQueryService.class);
    private final ScheduledSessionStartPolicyService startPolicy = mock(ScheduledSessionStartPolicyService.class);
    private final ScheduledProcessHealthRegistry processHealth = new ScheduledProcessHealthRegistry();
    private final MockEnvironment environment = new MockEnvironment();
    private DashboardSystemHealthService service;

    @BeforeEach
    void setUp() throws ReflectiveOperationException {
        when(healthEndpoint.health()).thenReturn(health(Status.UP));
        when(healthEndpoint.healthForPath("db")).thenReturn(health(Status.UP));
        when(startPolicy.gracePeriodMinutes()).thenReturn(5);
        service = new DashboardSystemHealthService(
                healthEndpoint, jdbc, ledger, startPolicy, processHealth, environment);
    }

    @Test
    void reportsSanitizedStatusCountsAndLatestSweepEvidence() throws Exception {
        stubDatabaseAggregates(1, 0, 2, 1, 1);
        @SuppressWarnings("unchecked")
        Page<FinancialLedgerIntegrityItem> integrityPage = mock(Page.class);
        when(integrityPage.getTotalElements()).thenReturn(1L);
        when(ledger.unbalancedJournals(isNull(), any(PageRequest.class))).thenReturn(integrityPage);
        when(ledger.walletReconciliationExceptionCount()).thenReturn(2L);
        Instant observedAt = Instant.now();
        processHealth.started(ScheduledProcessHealthRegistry.GAME_DRAW_SWEEP, observedAt.minusSeconds(1));
        processHealth.succeeded(ScheduledProcessHealthRegistry.GAME_DRAW_SWEEP, observedAt);
        processHealth.recordOverdueWins(3, 0, observedAt);
        processHealth.register(new ScheduledProcessHealthRegistry.ProcessDefinition(
                "test-process", "Test process", 1_000, 0, true, false, observedAt));
        processHealth.started("test-process", observedAt.minusSeconds(1));
        processHealth.failed("test-process", observedAt, new IllegalStateException("private failure detail"));

        Map<String, DashboardSystemHealthIndicator> indicators = service.get().indicators().stream()
                .collect(Collectors.toMap(DashboardSystemHealthIndicator::id, Function.identity()));

        assertThat(indicators).containsKeys(
                "BACKEND_API", "DATABASE", "GAME_DRAW_SCHEDULER", "GAME_REMINDER_SCHEDULER", "OVERDUE_SESSIONS",
                "STALLED_LIVE_SESSIONS", "FAILED_SCHEDULED_OPERATIONS", "OVERDUE_WIN_CLAIMS",
                "DELAYED_PRIZE_SETTLEMENTS", "FINANCIAL_RECONCILIATION", "WALLET_LEDGER_RECONCILIATION",
                "SOURCE_JOURNAL_COMPLETENESS", "NOTIFICATION_BACKLOG", "FAILED_NOTIFICATIONS",
                "SCHEDULED_PROCESS_FAILURES", "AUTOMATIC_CLAIM_FAILURES");
        assertThat(indicators.get("BACKEND_API").category()).isEqualTo(DashboardSystemHealthCategory.HEALTHY);
        assertThat(indicators.get("GAME_DRAW_SCHEDULER").category()).isEqualTo(DashboardSystemHealthCategory.HEALTHY);
        assertThat(indicators.get("OVERDUE_SESSIONS").category()).isEqualTo(DashboardSystemHealthCategory.WARNING);
        assertThat(indicators.get("OVERDUE_SESSIONS").count()).isEqualTo(1L);
        assertThat(indicators.get("STALLED_LIVE_SESSIONS").category()).isEqualTo(DashboardSystemHealthCategory.HEALTHY);
        assertThat(indicators.get("FAILED_SCHEDULED_OPERATIONS").count()).isEqualTo(2L);
        assertThat(indicators.get("OVERDUE_WIN_CLAIMS").count()).isEqualTo(3L);
        assertThat(indicators.get("DELAYED_PRIZE_SETTLEMENTS").category()).isEqualTo(DashboardSystemHealthCategory.WARNING);
        assertThat(indicators.get("FINANCIAL_RECONCILIATION").category()).isEqualTo(DashboardSystemHealthCategory.CRITICAL);
        assertThat(indicators.get("FINANCIAL_RECONCILIATION").href())
                .isEqualTo("/finance/ledger?tab=journal-integrity&currency=ALL");
        assertThat(indicators.get("WALLET_LEDGER_RECONCILIATION").count()).isEqualTo(2L);
        assertThat(indicators.get("SOURCE_JOURNAL_COMPLETENESS").state()).isEqualTo("CHECK_ON_DEMAND");
        assertThat(indicators.get("FAILED_NOTIFICATIONS").count()).isEqualTo(1L);
        assertThat(indicators.get("FAILED_NOTIFICATIONS").href()).isEqualTo("/notifications");
        assertThat(indicators.get("SCHEDULED_PROCESS_FAILURES").count()).isEqualTo(1L);
        assertThat(indicators.values()).allSatisfy(indicator -> {
            assertThat(indicator).hasNoNullFieldsOrPropertiesExcept("state", "count", "lastObservedAt", "href");
        });
    }

    @Test
    void doesNotReportDatabaseDependentMetricsAsHealthyWhenDatabaseIsDown() throws ReflectiveOperationException {
        when(healthEndpoint.healthForPath("db")).thenReturn(health(Status.DOWN));

        Map<String, DashboardSystemHealthIndicator> indicators = service.get().indicators().stream()
                .collect(Collectors.toMap(DashboardSystemHealthIndicator::id, Function.identity()));

        assertThat(indicators.get("DATABASE").category()).isEqualTo(DashboardSystemHealthCategory.CRITICAL);
        assertThat(indicators.get("OVERDUE_SESSIONS").category()).isEqualTo(DashboardSystemHealthCategory.UNKNOWN);
        assertThat(indicators.get("OVERDUE_SESSIONS").count()).isNull();
        assertThat(indicators.get("FINANCIAL_RECONCILIATION").count()).isNull();
        verify(jdbc, never()).query(anyString(), any(ResultSetExtractor.class), any(Object[].class));
        verify(ledger, never()).unbalancedJournals(any(), any());
        verify(ledger, never()).walletReconciliationExceptionCount();
    }

    @Test
    void marksDisabledSchedulersUnknownInsteadOfHealthy() throws Exception {
        environment.setProperty("app.jobs.enabled", "false");
        environment.setProperty("app.reporting.schedules-enabled", "false");
        stubDatabaseAggregates(0, 0, 0, 0, 0);
        @SuppressWarnings("unchecked")
        Page<FinancialLedgerIntegrityItem> integrityPage = mock(Page.class);
        when(integrityPage.getTotalElements()).thenReturn(0L);
        when(ledger.unbalancedJournals(isNull(), any(PageRequest.class))).thenReturn(integrityPage);

        Map<String, DashboardSystemHealthIndicator> indicators = service.get().indicators().stream()
                .collect(Collectors.toMap(DashboardSystemHealthIndicator::id, Function.identity()));

        assertThat(indicators.get("GAME_DRAW_SCHEDULER").category()).isEqualTo(DashboardSystemHealthCategory.UNKNOWN);
        assertThat(indicators.get("GAME_DRAW_SCHEDULER").state()).isEqualTo("DISABLED");
        assertThat(indicators.get("OVERDUE_SESSIONS").category()).isEqualTo(DashboardSystemHealthCategory.UNKNOWN);
        assertThat(indicators.get("FAILED_SCHEDULED_OPERATIONS").category()).isEqualTo(DashboardSystemHealthCategory.UNKNOWN);
        assertThat(indicators.get("OVERDUE_WIN_CLAIMS").count()).isNull();
    }

    @Test
    void marksDatabaseEvidenceUnknownWhenAnAggregationQueryFails() {
        doAnswer(invocation -> {
            throw new DataAccessResourceFailureException("database secret detail");
        }).when(jdbc).query(anyString(), any(ResultSetExtractor.class), any(Object[].class));

        var response = service.get();
        Map<String, DashboardSystemHealthIndicator> indicators = response.indicators().stream()
                .collect(Collectors.toMap(DashboardSystemHealthIndicator::id, Function.identity()));

        assertThat(indicators).hasSize(response.indicators().size());
        assertThat(indicators.get("DATABASE").category()).isEqualTo(DashboardSystemHealthCategory.UNKNOWN);
        assertThat(indicators.get("OVERDUE_SESSIONS").category()).isEqualTo(DashboardSystemHealthCategory.UNKNOWN);
        assertThat(indicators.get("OVERDUE_SESSIONS").count()).isNull();
        assertThat(response.toString()).doesNotContain("database secret detail");
        verify(ledger, never()).unbalancedJournals(any(), any());
        verify(ledger, never()).walletReconciliationExceptionCount();
    }

    @Test
    void clearsConsecutiveSchedulerFailuresAfterSuccessfulExecution() {
        processHealth.started(ScheduledProcessHealthRegistry.GAME_DRAW_SWEEP, Instant.now().minusSeconds(10));
        processHealth.failed(ScheduledProcessHealthRegistry.GAME_DRAW_SWEEP, Instant.now().minusSeconds(9));
        processHealth.started(ScheduledProcessHealthRegistry.GAME_DRAW_SWEEP, Instant.now().minusSeconds(1));
        processHealth.succeeded(ScheduledProcessHealthRegistry.GAME_DRAW_SWEEP, Instant.now());

        assertThat(processHealth.heartbeat(ScheduledProcessHealthRegistry.GAME_DRAW_SWEEP).consecutiveFailures())
                .isZero();
    }

    private void stubDatabaseAggregates(long overdueSessions, long stalledSessions, long failedReports,
            long pendingSettlements, long notificationFailures) throws Exception {
        Instant observedAt = Instant.now().minusSeconds(60);
        org.mockito.stubbing.Answer<Object> answer = invocation -> {
            String sql = invocation.getArgument(0);
            @SuppressWarnings("unchecked")
            ResultSetExtractor<Object> extractor = invocation.getArgument(1);
            ResultSet resultSet = mock(ResultSet.class);
            when(resultSet.next()).thenReturn(true);
            when(resultSet.getTimestamp("observed_at")).thenReturn(Timestamp.from(observedAt));
            when(resultSet.getLong("item_count")).thenReturn(
                    sql.contains("scheduled_report_executions") ? failedReports
                            : sql.contains("bingo_prize_entitlements") ? pendingSettlements
                                    : sql.contains("bingo_draw_events") ? stalledSessions : overdueSessions);
            when(resultSet.getLong("failures")).thenReturn(notificationFailures);
            when(resultSet.getLong("failed_sessions")).thenReturn(0L);
            when(resultSet.getLong("persistent_failures")).thenReturn(0L);
            when(resultSet.getLong("successes")).thenReturn(2L);
            return extractor.extractData(resultSet);
        };
        doAnswer(answer).when(jdbc).query(anyString(), any(ResultSetExtractor.class), any(Object[].class));
        doAnswer(answer).when(jdbc).query(anyString(), any(ResultSetExtractor.class));
    }

    private HealthDescriptor health(Status status) throws ReflectiveOperationException {
        Constructor<IndicatedHealthDescriptor> constructor =
                IndicatedHealthDescriptor.class.getDeclaredConstructor(Health.class);
        constructor.setAccessible(true);
        return constructor.newInstance(Health.status(status).build());
    }
}
