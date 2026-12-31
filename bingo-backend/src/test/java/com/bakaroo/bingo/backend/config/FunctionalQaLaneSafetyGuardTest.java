package com.bakaroo.bingo.backend.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class FunctionalQaLaneSafetyGuardTest {
    private final AtomicBoolean initialized = new AtomicBoolean();
    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withBean(FunctionalQaLaneSafetyGuard.class)
            .withBean("ordinaryBean", Object.class, () -> {
                initialized.set(true);
                return new Object();
            })
            .withInitializer(context -> context.getEnvironment().setActiveProfiles("qa"))
            .withPropertyValues(
                    "app.qa.lane=local-functional",
                    "spring.datasource.url=jdbc:mysql://127.0.0.1:3306/bingo_qa_test?createDatabaseIfNotExist=false",
                    "spring.datasource.username=qa_runner",
                    "spring.flyway.schemas=bingo_qa_test",
                    "spring.flyway.default-schema=bingo_qa_test",
                    "spring.flyway.locations=classpath:db/migration/common,classpath:db/migration/test,classpath:db/migration/history-release",
                    "spring.flyway.enabled=true",
                    "spring.flyway.create-schemas=false",
                    "spring.flyway.clean-disabled=true",
                    "spring.flyway.validate-on-migrate=true",
                    "spring.jpa.hibernate.ddl-auto=validate",
                    "app.wallet.deposit-simulation-enabled=false",
                    "app.wallet.adjustment-simulation-enabled=false",
                    "app.qa.synthetic-financial-tests-enabled=false",
                    "app.notifications.external-delivery-enabled=false",
                    "app.notifications.fcm.enabled=false",
                    "app.email.provider=smtp",
                    "spring.mail.host=127.0.0.1",
                    "spring.mail.port=1025",
                    "spring.mail.properties.mail.smtp.auth=false",
                    "spring.mail.properties.mail.smtp.starttls.enable=false",
                    "spring.mail.properties.mail.smtp.starttls.required=false");

    @Test
    void acceptsFunctionalQaWithoutConnecting() {
        runner.run(context -> assertThat(context).hasNotFailed());
        assertThat(initialized).isTrue();
    }

    @Test
    void rejectsUnsafeTargetsAndSettingsBeforeCreatingBeans() {
        for (String property : new String[] {
                "spring.datasource.url=jdbc:mysql://127.0.0.1:3306/bingo?createDatabaseIfNotExist=false",
                "spring.datasource.url=jdbc:mysql://127.0.0.1:3306/bingo_qa_test?createDatabaseIfNotExist=true",
                "spring.datasource.url=jdbc:mysql://127.0.0.1:3306/bingo_qa_test?createDatabaseIfNotExist=false&createDatabaseIfNotExist=true",
                "spring.datasource.username=root",
                "spring.flyway.url=jdbc:mysql://127.0.0.1:3306/bingo",
                "spring.flyway.user=other",
                "spring.flyway.schemas=bingo",
                "spring.flyway.locations=classpath:db/migration/production",
                "spring.flyway.locations=classpath:db/migration/common,classpath:db/migration/test,classpath:db/migration/history-local",
                "spring.flyway.create-schemas=true",
                "spring.flyway.clean-disabled=false",
                "spring.flyway.validate-on-migrate=false",
                "spring.jpa.hibernate.ddl-auto=update",
                "app.qa.bootstrap.enabled=true",
                "app.wallet.deposit-simulation-enabled=true",
                "app.notifications.external-delivery-enabled=true",
                "app.notifications.fcm.enabled=true",
                "app.email.provider=graph",
                "spring.mail.host=smtp.gmail.com",
                "spring.mail.port=587",
                "spring.mail.properties.mail.smtp.auth=true",
                "spring.mail.properties.mail.smtp.starttls.enable=true",
                "spring.mail.properties.mail.smtp.starttls.required=true"
        }) {
            initialized.set(false);
            runner.withPropertyValues(property).run(context -> assertThat(context).hasFailed());
            assertThat(initialized).isFalse();
        }
        runner.withInitializer(context -> context.getEnvironment().setActiveProfiles("prod"))
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    void functionalOverridesTakePrecedenceOverQaDefaults() {
        new ApplicationContextRunner()
                .withInitializer(new ConfigDataApplicationContextInitializer())
                .withBean(FunctionalQaLaneSafetyGuard.class)
                .withPropertyValues(
                        "spring.profiles.active=qa",
                        "spring.config.location=classpath:/",
                        "spring.config.additional-location=classpath:qa-functional-overrides.yml",
                        "BINGO_TEST_MYSQL_URL=jdbc:mysql://127.0.0.1:3306/bingo_qa_test?createDatabaseIfNotExist=false",
                        "BINGO_TEST_MYSQL_USERNAME=qa_runner",
                        "BINGO_TEST_MYSQL_PASSWORD=synthetic")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context.getEnvironment().getProperty("spring.flyway.user")).isEqualTo("qa_runner");
                    assertThat(context.getEnvironment().getProperty("app.qa.lane")).isEqualTo("local-functional");
                });
    }
}
