package com.bakaroo.bingo.backend.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import org.flywaydb.core.api.MigrationVersion;
import org.junit.jupiter.api.Test;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.io.ClassPathResource;
import org.springframework.mock.env.MockEnvironment;

class FlywayMigrationLocationsTest {
    private static final Pattern VERSIONED_MIGRATION = Pattern.compile("^V(\\d+(?:\\.\\d+)*)__.*\\.sql$");

    @Test
    void profilesSelectOnlyTheirCompatibleHistory() throws Exception {
        assertThat(locations("application.yml"))
                .isEqualTo("classpath:db/migration/common,classpath:db/migration/test,classpath:db/migration/history-release");
        assertThat(locations("application-dev.yml"))
                .isEqualTo("classpath:db/migration/common,classpath:db/migration/production,classpath:db/migration/history-local");
        assertThat(locations("application-prod.yml"))
                .isEqualTo("classpath:db/migration/common,classpath:db/migration/production,classpath:db/migration/history-release");
        assertThat(locations("qa-functional-overrides.yml"))
                .isEqualTo("classpath:db/migration/common,classpath:db/migration/test,classpath:db/migration/history-release");
    }

    @Test
    void configuredHistoriesHaveNoDuplicateMigrationVersions() throws Exception {
        assertUniqueVersions("common", "test", "history-release");
        assertUniqueVersions("common", "production", "history-release");
        assertUniqueVersions("common", "production", "history-local");
    }

    private String locations(String resource) throws Exception {
        var environment = new MockEnvironment();
        new YamlPropertySourceLoader().load(resource, new ClassPathResource(resource))
                .forEach(environment.getPropertySources()::addFirst);
        return environment.getProperty("spring.flyway.locations");
    }

    private void assertUniqueVersions(String... locations) throws Exception {
        List<MigrationVersion> versions = new ArrayList<>();
        for (String location : locations) {
            var resource = new ClassPathResource("db/migration/" + location);
            try (var files = Files.walk(Path.of(resource.getURI()))) {
                for (Path file : files.filter(Files::isRegularFile).toList()) {
                    var matcher = VERSIONED_MIGRATION.matcher(file.getFileName().toString());
                    if (matcher.matches()) {
                        versions.add(MigrationVersion.fromVersion(matcher.group(1)));
                    }
                }
            }
        }
        assertThat(versions).as("Flyway versions in %s", List.of(locations)).doesNotHaveDuplicates();
    }
}
