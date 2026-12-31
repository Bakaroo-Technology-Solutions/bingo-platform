package com.bakaroo.bingo.backend.config;

import java.net.URI;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.sql.DataSource;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.stereotype.Component;

@Component
@Profile("qa")
@ConditionalOnProperty(prefix = "app.qa", name = "lane", havingValue = "local-functional")
public class AndroidTestScheduledJobSafetyGuard implements SmartInitializingSingleton {
    private static final String EXPECTED_DATABASE = "bingo_qa_test";
    private static final Map<String, String> JOB_FLAGS = Map.ofEntries(
            Map.entry("game-live-draw", "app.jobs.live-draw-enabled"),
            Map.entry("scheduled-session-start", "app.jobs.scheduled-session-start-enabled"),
            Map.entry("policy-activation", "app.jobs.policy-activation-enabled"),
            Map.entry("automatic-claim-sweep", "app.jobs.automatic-claim-sweep-enabled"),
            Map.entry("overdue-win-report", "app.jobs.unclaimed-win-report-enabled"),
            Map.entry("scheduled-reports", "app.reporting.schedules-enabled"),
            Map.entry("payment-gateway-matching-recovery",
                    "app.payment-gateway.matching-recovery-enabled"),
            Map.entry("payment-gateway-financial-reconciliation",
                    "app.payment-gateway.financial-reconciliation-enabled"),
            Map.entry("payment-gateway-retention", "app.payment-gateway.retention-enabled"),
            Map.entry("notification-dispatch", "app.notifications.scheduled-dispatch-enabled"),
            Map.entry("game-reminders", "app.notifications.game-reminders-enabled"));

    private final Environment environment;
    private final DataSource dataSource;
    private final Map<String, Boolean> stateChangingJobs;
    private final List<String> enabledJobs;
    private final List<String> unexpectedEnabledJobs;
    private final boolean appJobsEnabled;
    private final boolean taskSchedulingEnabled;

    public AndroidTestScheduledJobSafetyGuard(Environment environment, DataSource dataSource) {
        this.environment = environment;
        this.dataSource = dataSource;
        this.appJobsEnabled = environment.getProperty("app.jobs.enabled", Boolean.class, true);
        this.taskSchedulingEnabled = environment.getProperty(
                "spring.task.scheduling.enabled", Boolean.class, true);
        Map<String, Boolean> settings = new LinkedHashMap<>();
        JOB_FLAGS.forEach((job, property) ->
                settings.put(job, environment.getProperty(property, Boolean.class, true)));
        this.stateChangingJobs = Collections.unmodifiableMap(settings);
        this.enabledJobs = settings.entrySet().stream()
                .filter(Map.Entry::getValue)
                .map(Map.Entry::getKey)
                .toList();
        String allowedSetting = environment.getProperty("app.qa.scheduled-jobs.allowed-jobs", "");
        Set<String> allowedJobs = Arrays.stream(allowedSetting.split(","))
                .map(String::trim)
                .filter(value -> !value.isEmpty())
                .collect(java.util.stream.Collectors.toUnmodifiableSet());
        this.unexpectedEnabledJobs = enabledJobs.stream()
                .filter(job -> !allowedJobs.contains(job))
                .toList();
    }

    @Override
    public void afterSingletonsInstantiated() {
        if (appJobsEnabled != taskSchedulingEnabled) {
            throw new IllegalStateException(
                    "Android-test global scheduling controls must agree; set both app.jobs.enabled and "
                            + "spring.task.scheduling.enabled to the same value.");
        }
        requireDisabled("app.wallet.deposit-simulation-enabled");
        requireDisabled("app.wallet.adjustment-simulation-enabled");
        requireDisabled("app.qa.synthetic-financial-tests-enabled");
        requireDisabled("app.notifications.external-delivery-enabled");
        requireDisabled("app.notifications.fcm.enabled");
        requireLocalEmailSink();

        String authorizationId = environment.getProperty("app.qa.scheduled-jobs.authorization-id", "");
        String expectedDatabase = environment.getProperty("app.qa.scheduled-jobs.expected-database", "");
        String allowedSetting = environment.getProperty("app.qa.scheduled-jobs.allowed-jobs", "");
        if (!appJobsEnabled) {
            if (!enabledJobs.isEmpty() || !authorizationId.isBlank() || !expectedDatabase.isBlank()
                    || !allowedSetting.isBlank()) {
                throw new IllegalStateException(
                        "Android-test job-specific settings conflict with disabled global scheduling.");
            }
            return;
        }

        if (enabledJobs.isEmpty()
                || !authorizationId.matches("QA_PLATFORM_\\d{8}_\\d{6}(?:_\\d{2})?")
                || !EXPECTED_DATABASE.equals(expectedDatabase)
                || !unexpectedEnabledJobs.isEmpty()
                || !Set.copyOf(Arrays.stream(allowedSetting.split(","))
                        .map(String::trim)
                        .filter(value -> !value.isEmpty())
                        .toList()).equals(Set.copyOf(enabledJobs))) {
            throw new IllegalStateException(
                    "Enabled android-test scheduled jobs require an exact run authorization, allowlist, and "
                            + "isolated database identity.");
        }
        verifyIsolatedDatabase(expectedDatabase);
    }

    public boolean appJobsEnabled() {
        return appJobsEnabled;
    }

    public boolean taskSchedulingEnabled() {
        return taskSchedulingEnabled;
    }

    public boolean globalSchedulingEnabled() {
        return appJobsEnabled && taskSchedulingEnabled;
    }

    public Map<String, Boolean> stateChangingJobs() {
        return stateChangingJobs;
    }

    public List<String> unexpectedEnabledJobs() {
        return unexpectedEnabledJobs;
    }

    private void requireDisabled(String property) {
        if (environment.getProperty(property, Boolean.class, false)) {
            throw new IllegalStateException("Android-test safety property must be disabled: " + property);
        }
    }

    private void requireLocalEmailSink() {
        if (!"smtp".equals(environment.getProperty("app.email.provider", "smtp"))
                || !"127.0.0.1".equals(environment.getProperty("spring.mail.host", ""))
                || environment.getProperty("spring.mail.port", Integer.class, -1) != 1025
                || environment.getProperty("spring.mail.properties.mail.smtp.auth", Boolean.class, true)
                || environment.getProperty(
                        "spring.mail.properties.mail.smtp.starttls.enable", Boolean.class, true)
                || environment.getProperty(
                        "spring.mail.properties.mail.smtp.starttls.required", Boolean.class, true)) {
            throw new IllegalStateException(
                    "Android-test email delivery must use the unauthenticated loopback SMTP sink.");
        }
    }

    private void verifyIsolatedDatabase(String expectedDatabase) {
        try (Connection connection = dataSource.getConnection()) {
            String jdbcUrl = connection.getMetaData().getURL();
            URI uri = URI.create(jdbcUrl.substring("jdbc:".length()));
            if (!"mysql".equals(uri.getScheme())
                    || !"127.0.0.1".equals(uri.getHost())
                    || uri.getPort() != 3306
                    || !expectedDatabase.equals(uri.getPath().replaceFirst("^/", ""))
                    || !expectedDatabase.equals(connection.getCatalog())) {
                throw new IllegalStateException(
                        "Authorized android-test jobs require the exact local isolated database.");
            }
            try (Statement statement = connection.createStatement();
                    ResultSet identity = statement.executeQuery("SELECT DATABASE(), @@port")) {
                if (!identity.next()
                        || !expectedDatabase.equals(identity.getString(1))
                        || identity.getInt(2) != 3306) {
                    throw new IllegalStateException(
                            "Authorized android-test jobs require the exact local isolated database.");
                }
            }
        } catch (SQLException failure) {
            throw new IllegalStateException(
                    "Could not verify the authorized android-test scheduler database ("
                            + failure.getClass().getSimpleName() + ").");
        }
    }
}
