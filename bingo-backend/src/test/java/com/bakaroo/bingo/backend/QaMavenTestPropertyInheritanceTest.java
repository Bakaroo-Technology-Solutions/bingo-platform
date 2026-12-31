package com.bakaroo.bingo.backend;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.junit.jupiter.SpringExtension;

@ActiveProfiles("qa")
@TestPropertySource(locations = "classpath:qa-maven-overrides.yml", factory = YamlTestPropertySourceFactory.class)
abstract class QaMavenPropertyTestBase {
}

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = QaMavenTestPropertyInheritanceTest.EmptyConfiguration.class,
        initializers = ConfigDataApplicationContextInitializer.class)
@TestPropertySource(properties = "spring.flyway.enabled=false")
class QaMavenTestPropertyInheritanceTest extends QaMavenPropertyTestBase {
    @Autowired
    Environment environment;

    @Test
    void inheritsQaLaneAndAllowsIndividualTestOverrides() {
        assertThat(environment.getActiveProfiles()).containsExactly("qa");
        assertThat(environment.getProperty("app.qa.lane")).isEqualTo("maven-integration");
        assertThat(environment.getProperty("spring.flyway.enabled")).isEqualTo("false");
        assertThat(environment.getProperty("app.qa.bootstrap.enabled")).isEqualTo("false");
        assertThat(environment.getProperty("app.rbac.migration-preflight.require-active-administrator"))
                .isEqualTo("false");
    }

    @Configuration
    static class EmptyConfiguration {
    }
}
