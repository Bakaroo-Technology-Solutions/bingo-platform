package com.bakaroo.bingo.backend.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class EnvironmentProfileGuardTest {
    private final AtomicBoolean initialized = new AtomicBoolean();
    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withPropertyValues("spring.profiles.active=")
            .withBean(EnvironmentProfileGuard.class)
            .withBean("ordinaryBean", Object.class, () -> {
                initialized.set(true);
                return new Object();
            });

    @Test
    void rejectsImplicitProductionBeforeCreatingApplicationBeans() {
        contextRunner
                .withInitializer(context -> context.getEnvironment().setDefaultProfiles("prod"))
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure())
                            .hasMessageContaining("prod profile must be explicitly activated");
                    assertThat(initialized).isFalse();
                });
    }

    @Test
    void permitsExplicitProductionActivation() {
        contextRunner
                .withInitializer(context -> context.getEnvironment().setActiveProfiles("prod"))
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(initialized).isTrue();
                });
    }

    @Test
    void rejectsProductionMixedWithQaBeforeCreatingApplicationBeans() {
        contextRunner
                .withInitializer(context -> context.getEnvironment().setActiveProfiles("prod", "qa"))
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure())
                            .hasMessageContaining("Exactly one backend environment profile");
                    assertThat(initialized).isFalse();
                });
    }

    @Test
    void rejectsUnsupportedProfilesBeforeCreatingApplicationBeans() {
        for (String profile : new String[] {"local", "staging", "production", "performance-test", "test", "android-test"}) {
            initialized.set(false);
            contextRunner.withInitializer(context -> context.getEnvironment().setActiveProfiles(profile))
                    .run(context -> {
                        assertThat(context).hasFailed();
                        assertThat(context.getStartupFailure()).hasMessageContaining("Unsupported backend");
                        assertThat(initialized).isFalse();
                    });
        }
    }

    @Test
    void permitsDevelopmentAsTheDefaultProfile() {
        contextRunner.withInitializer(context -> context.getEnvironment().setDefaultProfiles("dev"))
                .run(context -> assertThat(context).hasNotFailed());
    }

    @Test
    void qaRequiresAnExplicitGuardedLaneBeforeCreatingBeans() {
        var qa = contextRunner.withInitializer(context -> context.getEnvironment().setActiveProfiles("qa"));
        for (String lane : new String[] {"", "unrecognized"}) {
            initialized.set(false);
            qa.withPropertyValues("app.qa.lane=" + lane).run(context -> {
                assertThat(context).hasFailed();
                assertThat(context.getStartupFailure()).hasMessageContaining("guarded app.qa.lane");
                assertThat(initialized).isFalse();
            });
        }
        for (String lane : new String[] {"local-functional", "maven-integration", "performance"}) {
            qa.withPropertyValues("app.qa.lane=" + lane)
                    .run(context -> assertThat(context).hasNotFailed());
        }
    }
}
