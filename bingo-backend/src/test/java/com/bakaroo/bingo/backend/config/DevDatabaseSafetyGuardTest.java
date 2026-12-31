package com.bakaroo.bingo.backend.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class DevDatabaseSafetyGuardTest {
    private static final String URL = "jdbc:mysql://localhost:3306/bingo?createDatabaseIfNotExist=false";
    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withInitializer(context -> context.getEnvironment().setActiveProfiles("dev"))
            .withBean(DevDatabaseSafetyGuard.class)
            .withPropertyValues("spring.datasource.url=" + URL);

    @Test
    void acceptsTheExistingLocalDevelopmentSchema() {
        runner.run(context -> assertThat(context).hasNotFailed());
    }

    @Test
    void appliesToDefaultDevButNotQa() {
        new ApplicationContextRunner().withBean(DevDatabaseSafetyGuard.class)
                .withInitializer(context -> context.getEnvironment().setDefaultProfiles("dev"))
                .withPropertyValues("spring.profiles.active=",
                        "spring.datasource.url=jdbc:mysql://localhost:3306/other?createDatabaseIfNotExist=false")
                .run(context -> assertThat(context).hasFailed());
        new ApplicationContextRunner().withBean(DevDatabaseSafetyGuard.class)
                .withInitializer(context -> context.getEnvironment().setActiveProfiles("qa"))
                .withPropertyValues("spring.datasource.url=jdbc:mysql://127.0.0.1:3306/bingo_qa_test")
                .run(context -> assertThat(context).hasNotFailed());
    }

    @Test
    void rejectsOtherTargetsAndFlywayOverrides() {
        for (String property : new String[] {
                "spring.datasource.url=jdbc:mysql://localhost:3306/bingo_dev?createDatabaseIfNotExist=false",
                "spring.datasource.url=jdbc:mysql://example.invalid:3306/bingo?createDatabaseIfNotExist=false",
                "spring.datasource.url=jdbc:mysql://localhost:3306/bingo?createDatabaseIfNotExist=true",
                "spring.flyway.url=jdbc:mysql://localhost:3306/other",
                "spring.flyway.schemas=other",
                "spring.flyway.default-schema=other"
        }) {
            var subject = new ApplicationContextRunner().withBean(DevDatabaseSafetyGuard.class)
                    .withInitializer(context -> context.getEnvironment().setActiveProfiles("dev"))
                    .withPropertyValues(property);
            if (!property.startsWith("spring.datasource.url=")) {
                subject = subject.withPropertyValues("spring.datasource.url=" + URL);
            }
            subject
                    .run(context -> assertThat(context).hasFailed());
        }
    }
}
