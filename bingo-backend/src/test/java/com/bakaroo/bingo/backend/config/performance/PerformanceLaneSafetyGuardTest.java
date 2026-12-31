package com.bakaroo.bingo.backend.config.performance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import com.bakaroo.bingo.backend.feature.auth.security.StaffRbacInitializationValidationRunner;
import com.bakaroo.bingo.backend.feature.auth.security.StaffRbacMigrationSafetyCallback;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class PerformanceLaneSafetyGuardTest {
    private final AtomicBoolean initialized = new AtomicBoolean();
    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withBean(PerformanceLaneSafetyGuard.class)
            .withBean("ordinaryBean", Object.class, () -> {
                initialized.set(true);
                return new Object();
            })
            .withInitializer(context -> context.getEnvironment().setActiveProfiles("qa"))
            .withPropertyValues(
                    "app.qa.lane=performance",
                    "spring.datasource.url=jdbc:mysql://127.0.0.1:3306/bingo_perf_test?createDatabaseIfNotExist=false",
                    "spring.datasource.username=bingo_perf_runner",
                    "app.performance.expected-catalog=bingo_perf_test",
                    "spring.flyway.enabled=false",
                    "spring.sql.init.mode=never",
                    "spring.jpa.hibernate.ddl-auto=validate",
                    "app.jobs.enabled=false",
                    "spring.task.scheduling.enabled=false",
                    "app.notifications.external-delivery-enabled=false",
                    "app.notifications.fcm.enabled=false",
                    "app.email.provider=smtp",
                    "spring.mail.host=127.0.0.1",
                    "spring.mail.port=1025",
                    "spring.mail.properties.mail.smtp.auth=false",
                    "spring.mail.properties.mail.smtp.starttls.enable=false",
                    "spring.mail.properties.mail.smtp.starttls.required=false");

    @Test
    void acceptsOnlyTheIsolatedQaPerformanceSettings() {
        contextRunner.run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(initialized).isTrue();
        });
    }

    @Test
    void rejectsAnotherActiveProfileBeforeCreatingBeans() {
        contextRunner.withInitializer(context -> context.getEnvironment().setActiveProfiles("qa", "dev"))
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(initialized).isFalse();
                });
    }

    @Test
    void rejectsEachUnsafeSettingBeforeCreatingBeans() {
        for (String setting : new String[] {
                "spring.flyway.enabled=true",
                "spring.sql.init.mode=always",
                "spring.jpa.hibernate.ddl-auto=update",
                "app.jobs.enabled=true",
                "spring.task.scheduling.enabled=true",
                "app.qa.bootstrap.enabled=true",
                "app.notifications.external-delivery-enabled=true",
                "app.notifications.fcm.enabled=true",
                "app.email.provider=graph",
                "spring.mail.host=smtp.gmail.com",
                "spring.datasource.url=jdbc:mysql://remote.example:3306/bingo_perf_test",
                "spring.datasource.url=jdbc:mysql://127.0.0.1:3306/bingo",
                "spring.datasource.url=jdbc:mysql://127.0.0.1:3306/bingo_perf_test?createDatabaseIfNotExist=true",
                "spring.datasource.username=root",
                "app.performance.expected-catalog=bingo"
        }) {
            initialized.set(false);
            contextRunner.withPropertyValues(setting).run(context -> {
                assertThat(context).hasFailed();
                assertThat(initialized).isFalse();
            });
        }
    }

    @Test
    void performanceOverridesTakePrecedenceOverQaDefaults() {
        new ApplicationContextRunner()
                .withInitializer(new ConfigDataApplicationContextInitializer())
                .withBean(PerformanceLaneSafetyGuard.class)
                .withPropertyValues(
                        "spring.profiles.active=qa",
                        "spring.config.location=classpath:/",
                        "spring.config.additional-location=classpath:qa-performance-overrides.yml",
                        "BINGO_PERF_MYSQL_URL=jdbc:mysql://127.0.0.1:3306/bingo_perf_test",
                        "BINGO_PERF_MYSQL_DATABASE=bingo_perf_test",
                        "BINGO_PERF_MYSQL_USERNAME=bingo_perf_runner",
                        "BINGO_PERF_MYSQL_PASSWORD=synthetic")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context.getEnvironment().getProperty("spring.datasource.url"))
                            .isEqualTo("jdbc:mysql://127.0.0.1:3306/bingo_perf_test");
                    assertThat(context.getEnvironment().getProperty("app.qa.lane"))
                            .isEqualTo("performance");
                });
    }

    @Test
    void staffInitializationValidationRemainsEnabledOutsideThePerformanceLane() {
        var runner = new ApplicationContextRunner()
                .withUserConfiguration(StaffRbacInitializationValidationRunner.class)
                .withBean(DataSource.class, () -> mock(DataSource.class))
                .withBean(StaffRbacMigrationSafetyCallback.class,
                        () -> mock(StaffRbacMigrationSafetyCallback.class));
        runner.withInitializer(context -> context.getEnvironment().setActiveProfiles("qa"))
                .run(context -> assertThat(context).hasSingleBean(StaffRbacInitializationValidationRunner.class));
        runner.withInitializer(context -> context.getEnvironment().setActiveProfiles("prod"))
                .run(context -> assertThat(context).hasSingleBean(StaffRbacInitializationValidationRunner.class));
        runner.withInitializer(context -> context.getEnvironment().setActiveProfiles("qa"))
                .withPropertyValues("app.qa.lane=performance")
                .run(context -> assertThat(context).doesNotHaveBean(StaffRbacInitializationValidationRunner.class));
    }
}
