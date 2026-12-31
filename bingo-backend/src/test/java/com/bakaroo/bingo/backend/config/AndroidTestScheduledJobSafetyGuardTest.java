package com.bakaroo.bingo.backend.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.List;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.scheduling.annotation.ScheduledAnnotationBeanPostProcessor;

class AndroidTestScheduledJobSafetyGuardTest {
    private static final List<String> JOB_PROPERTIES = List.of(
            "app.jobs.live-draw-enabled",
            "app.jobs.scheduled-session-start-enabled",
            "app.jobs.policy-activation-enabled",
            "app.jobs.automatic-claim-sweep-enabled",
            "app.jobs.unclaimed-win-report-enabled",
            "app.reporting.schedules-enabled",
            "app.payment-gateway.matching-recovery-enabled",
            "app.payment-gateway.financial-reconciliation-enabled",
            "app.payment-gateway.retention-enabled",
            "app.notifications.scheduled-dispatch-enabled",
            "app.notifications.game-reminders-enabled");

    @Test
    void disabledAndroidTestDefaultsKeepEveryStateChangingJobOff() {
        var guard = new AndroidTestScheduledJobSafetyGuard(safeEnvironment(), mock(DataSource.class));

        guard.afterSingletonsInstantiated();

        assertThat(guard.globalSchedulingEnabled()).isFalse();
        assertThat(guard.stateChangingJobs()).containsOnlyKeys(
                "game-live-draw", "scheduled-session-start", "policy-activation",
                "automatic-claim-sweep", "overdue-win-report", "scheduled-reports",
                "payment-gateway-matching-recovery", "payment-gateway-financial-reconciliation",
                "payment-gateway-retention", "notification-dispatch", "game-reminders");
        assertThat(guard.stateChangingJobs()).allSatisfy((job, enabled) -> assertThat(enabled).isFalse());
        assertThat(guard.unexpectedEnabledJobs()).isEmpty();
    }

    @Test
    void contradictoryGlobalControlsFailClosed() {
        MockEnvironment environment = safeEnvironment()
                .withProperty("app.jobs.enabled", "true");
        var guard = new AndroidTestScheduledJobSafetyGuard(environment, mock(DataSource.class));

        assertThatThrownBy(guard::afterSingletonsInstantiated)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("global scheduling controls must agree");
    }

    @Test
    void missingIndividualJobFlagFailsClosedInsteadOfUsingAnEnabledFrameworkDefault() {
        MockEnvironment environment = safeEnvironment("app.jobs.policy-activation-enabled");
        var guard = new AndroidTestScheduledJobSafetyGuard(environment, mock(DataSource.class));

        assertThatThrownBy(guard::afterSingletonsInstantiated)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("job-specific settings conflict");
    }

    @Test
    void financialAndExternalNotificationControlsFailClosedWhenEnabled() {
        MockEnvironment financialEnvironment = safeEnvironment()
                .withProperty("app.wallet.deposit-simulation-enabled", "true");
        var financialGuard = new AndroidTestScheduledJobSafetyGuard(
                financialEnvironment, mock(DataSource.class));
        assertThatThrownBy(financialGuard::afterSingletonsInstantiated)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("app.wallet.deposit-simulation-enabled");

        MockEnvironment notificationEnvironment = safeEnvironment()
                .withProperty("app.notifications.external-delivery-enabled", "true");
        var notificationGuard = new AndroidTestScheduledJobSafetyGuard(
                notificationEnvironment, mock(DataSource.class));
        assertThatThrownBy(notificationGuard::afterSingletonsInstantiated)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("app.notifications.external-delivery-enabled");
    }

    @Test
    void explicitlyAuthorizedIsolatedJobCanRemainTestable() throws Exception {
        MockEnvironment environment = safeEnvironment()
                .withProperty("app.jobs.enabled", "true")
                .withProperty("spring.task.scheduling.enabled", "true")
                .withProperty("app.jobs.policy-activation-enabled", "true")
                .withProperty("app.qa.scheduled-jobs.authorization-id", "QA_PLATFORM_20261230_123348")
                .withProperty("app.qa.scheduled-jobs.expected-database", "bingo_qa_test")
                .withProperty("app.qa.scheduled-jobs.allowed-jobs", "policy-activation");
        var guard = new AndroidTestScheduledJobSafetyGuard(environment, isolatedDataSource());

        guard.afterSingletonsInstantiated();

        assertThat(guard.globalSchedulingEnabled()).isTrue();
        assertThat(guard.stateChangingJobs().get("policy-activation")).isTrue();
        assertThat(guard.unexpectedEnabledJobs()).isEmpty();
    }

    @Test
    void authorizedJobMustMatchTheExactAllowlist() {
        MockEnvironment environment = safeEnvironment()
                .withProperty("app.jobs.enabled", "true")
                .withProperty("spring.task.scheduling.enabled", "true")
                .withProperty("app.jobs.policy-activation-enabled", "true")
                .withProperty("app.qa.scheduled-jobs.authorization-id", "QA_PLATFORM_20261230_123348")
                .withProperty("app.qa.scheduled-jobs.expected-database", "bingo_qa_test")
                .withProperty("app.qa.scheduled-jobs.allowed-jobs", "scheduled-session-start");
        var guard = new AndroidTestScheduledJobSafetyGuard(environment, mock(DataSource.class));

        assertThatThrownBy(guard::afterSingletonsInstantiated)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("exact run authorization");
    }

    @Test
    void nonQaSchedulingDefaultsRemainEnabled() {
        new ApplicationContextRunner()
                .withUserConfiguration(ScheduledJobsConfiguration.class)
                .run(context -> assertThat(context)
                        .hasSingleBean(ScheduledAnnotationBeanPostProcessor.class));
    }

    @Test
    void eitherGlobalDisableSwitchDisablesScheduling() {
        new ApplicationContextRunner()
                .withUserConfiguration(ScheduledJobsConfiguration.class)
                .withPropertyValues("app.jobs.enabled=false")
                .run(context -> assertThat(context)
                        .doesNotHaveBean(ScheduledAnnotationBeanPostProcessor.class));
        new ApplicationContextRunner()
                .withUserConfiguration(ScheduledJobsConfiguration.class)
                .withPropertyValues("spring.task.scheduling.enabled=false")
                .run(context -> assertThat(context)
                        .doesNotHaveBean(ScheduledAnnotationBeanPostProcessor.class));
    }

    private MockEnvironment safeEnvironment() {
        return safeEnvironment(null);
    }

    private MockEnvironment safeEnvironment(String omittedJobProperty) {
        MockEnvironment environment = new MockEnvironment()
                .withProperty("app.jobs.enabled", "false")
                .withProperty("spring.task.scheduling.enabled", "false")
                .withProperty("app.wallet.deposit-simulation-enabled", "false")
                .withProperty("app.wallet.adjustment-simulation-enabled", "false")
                .withProperty("app.qa.synthetic-financial-tests-enabled", "false")
                .withProperty("app.notifications.external-delivery-enabled", "false")
                .withProperty("app.notifications.fcm.enabled", "false")
                .withProperty("app.email.provider", "smtp")
                .withProperty("spring.mail.host", "127.0.0.1")
                .withProperty("spring.mail.port", "1025")
                .withProperty("spring.mail.properties.mail.smtp.auth", "false")
                .withProperty("spring.mail.properties.mail.smtp.starttls.enable", "false")
                .withProperty("spring.mail.properties.mail.smtp.starttls.required", "false");
        JOB_PROPERTIES.stream()
                .filter(property -> !property.equals(omittedJobProperty))
                .forEach(property -> environment.setProperty(property, "false"));
        return environment;
    }

    private DataSource isolatedDataSource() throws Exception {
        DataSource dataSource = mock(DataSource.class);
        Connection connection = mock(Connection.class);
        DatabaseMetaData metadata = mock(DatabaseMetaData.class);
        Statement statement = mock(Statement.class);
        ResultSet identity = mock(ResultSet.class);
        when(dataSource.getConnection()).thenReturn(connection);
        when(connection.getMetaData()).thenReturn(metadata);
        when(metadata.getURL()).thenReturn("jdbc:mysql://127.0.0.1:3306/bingo_qa_test");
        when(connection.getCatalog()).thenReturn("bingo_qa_test");
        when(connection.createStatement()).thenReturn(statement);
        when(statement.executeQuery("SELECT DATABASE(), @@port")).thenReturn(identity);
        when(identity.next()).thenReturn(true);
        when(identity.getString(1)).thenReturn("bingo_qa_test");
        when(identity.getInt(2)).thenReturn(3306);
        return dataSource;
    }
}
