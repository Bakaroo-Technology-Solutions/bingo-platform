package com.bakaroo.bingo.backend.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import com.bakaroo.bingo.backend.YamlTestPropertySourceFactory;
import com.bakaroo.bingo.backend.feature.auth.security.StaffRbacInitializationValidationRunner;
import com.bakaroo.bingo.backend.feature.auth.security.StaffRbacMigrationSafetyCallback;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.support.EncodedResource;

class MavenIntegrationLaneSafetyGuardTest {
    private final AtomicBoolean initialized = new AtomicBoolean();
    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withBean(MavenIntegrationLaneSafetyGuard.class)
            .withBean("ordinaryBean", Object.class, () -> {
                initialized.set(true);
                return new Object();
            })
            .withInitializer(context -> context.getEnvironment().setActiveProfiles("qa"))
            .withPropertyValues(
                    "app.qa.lane=maven-integration",
                    "spring.datasource.url=jdbc:mysql://127.0.0.1:3306/bingo_qa_maven_test",
                    "spring.datasource.username=bingo_qa_maven_runner",
                    "spring.jpa.hibernate.ddl-auto=validate",
                    "app.jobs.enabled=false",
                    "app.notifications.external-delivery-enabled=false",
                    "app.notifications.fcm.enabled=false",
                    "app.email.provider=smtp",
                    "spring.mail.host=127.0.0.1",
                    "spring.mail.port=1025",
                    "spring.mail.properties.mail.smtp.auth=false",
                    "spring.mail.properties.mail.smtp.starttls.enable=false",
                    "spring.mail.properties.mail.smtp.starttls.required=false");

    @Test
    void acceptsDedicatedTargetWithoutConnecting() {
        runner.run(context -> assertThat(context).hasNotFailed());
        assertThat(initialized).isTrue();
    }

    @Test
    void rejectsUnsafeTargetsAndSettingsBeforeCreatingBeans() {
        for (String property : new String[] {
                "spring.datasource.url=jdbc:mysql://127.0.0.1:3306/bingo_qa_test",
                "spring.datasource.username=other",
                "spring.flyway.url=jdbc:mysql://127.0.0.1:3306/bingo_qa",
                "spring.flyway.user=other",
                "spring.jpa.hibernate.ddl-auto=update",
                "app.jobs.enabled=true",
                "app.qa.bootstrap.enabled=true",
                "app.email.provider=graph",
                "spring.mail.host=smtp.gmail.com",
                "app.notifications.external-delivery-enabled=true"
        }) {
            initialized.set(false);
            runner.withPropertyValues(property).run(context -> assertThat(context).hasFailed());
            assertThat(initialized).isFalse();
        }
        runner.withInitializer(context -> context.getEnvironment().setActiveProfiles("prod"))
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    void qaDefaultsAreOverriddenByTestOnlyConfiguration() throws Exception {
        var source = new YamlTestPropertySourceFactory().createPropertySource(null,
                new EncodedResource(new ClassPathResource("qa-maven-overrides.yml")));
        new ApplicationContextRunner()
                .withInitializer(new ConfigDataApplicationContextInitializer())
                .withInitializer(context -> context.getEnvironment().getPropertySources().addFirst(source))
                .withBean(MavenIntegrationLaneSafetyGuard.class)
                .withPropertyValues(
                        "spring.profiles.active=qa",
                        "spring.config.location=classpath:/",
                        "BINGO_MAVEN_MYSQL_URL=jdbc:mysql://127.0.0.1:3306/bingo_qa_maven_test",
                        "BINGO_MAVEN_MYSQL_USERNAME=bingo_qa_maven_runner",
                        "BINGO_MAVEN_MYSQL_PASSWORD=synthetic")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    var environment = context.getEnvironment();
                    assertThat(environment.getProperty("app.qa.lane")).isEqualTo("maven-integration");
                    assertThat(environment.getProperty("app.rbac.migration-preflight.require-active-administrator"))
                            .isEqualTo("false");
                    assertThat(environment.getProperty("spring.flyway.user")).isEqualTo("bingo_qa_maven_runner");
                });
    }

    @Test
    void startupRbacValidationIsSkippedOnlyForGuardedSpecialLanes() {
        var context = new ApplicationContextRunner()
                .withUserConfiguration(StaffRbacInitializationValidationRunner.class)
                .withBean(DataSource.class, () -> mock(DataSource.class))
                .withBean(StaffRbacMigrationSafetyCallback.class, () -> mock(StaffRbacMigrationSafetyCallback.class))
                .withInitializer(c -> c.getEnvironment().setActiveProfiles("qa"));
        context.run(c -> assertThat(c).hasSingleBean(StaffRbacInitializationValidationRunner.class));
        context.withPropertyValues("app.qa.lane=maven-integration")
                .run(c -> assertThat(c).doesNotHaveBean(StaffRbacInitializationValidationRunner.class));
    }
}
