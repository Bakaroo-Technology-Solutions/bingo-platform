package com.bakaroo.bingo.backend;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationInfo;
import org.flywaydb.core.api.MigrationInfoService;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class ReadOnlyFlywayCompatibilityTest {
    @Test
    void validatesSourceChecksumsAndCurrentSchemaWithoutRunningMigrations() {
        String envPrefix = System.getProperty("bingo.qa.readonly.env-prefix");
        String expectedVersion = System.getProperty("bingo.qa.flyway.version");
        assumeTrue(envPrefix != null && !envPrefix.isBlank(),
                "Read-only Flyway compatibility validation runs only when explicitly enabled for an approved local QA identity.");
        if (!Objects.equals(envPrefix, "BINGO_QA_READONLY_MYSQL")
                && !Objects.equals(envPrefix, "BINGO_QA_MAVEN_READONLY_MYSQL")) {
            throw new IllegalArgumentException("Only approved local read-only verification identities are supported.");
        }

        String url = requiredEnvironmentValue(envPrefix + "_URL");
        String username = requiredEnvironmentValue(envPrefix + "_USERNAME");
        String password = requiredEnvironmentValue(envPrefix + "_PASSWORD");
        if (expectedVersion == null || !expectedVersion.matches("\\d+")) {
            throw new IllegalArgumentException("An expected numeric Flyway version is required.");
        }

        URI target = URI.create(url.substring("jdbc:".length()));
        String schema = switch (envPrefix) {
            case "BINGO_QA_READONLY_MYSQL" -> "bingo_qa_test";
            case "BINGO_QA_MAVEN_READONLY_MYSQL" -> "bingo_qa_maven_test";
            default -> throw new IllegalArgumentException("Unsupported read-only QA schema.");
        };
        if (!url.startsWith("jdbc:mysql://")
                || url.matches("(?i).*createDatabaseIfNotExist\\s*=\\s*true.*")
                || !username.matches("[A-Za-z0-9_]+")
                || !"mysql".equals(target.getScheme())
                || !"127.0.0.1".equals(target.getHost())
                || target.getPort() != 3306
                || !schema.equals(target.getPath().replaceFirst("^/", ""))) {
            throw new IllegalArgumentException("Flyway compatibility validation requires the exact local QA schema.");
        }

        Flyway flyway = Flyway.configure()
                .dataSource(url, username, password)
                .locations("classpath:db/migration/common", "classpath:db/migration/test", "classpath:db/migration/history-release")
                .defaultSchema(schema)
                .schemas(schema)
                .table("flyway_schema_history")
                .createSchemas(false)
                .cleanDisabled(true)
                .load();
        flyway.validate();

        MigrationInfoService info = flyway.info();
        MigrationInfo current = info.current();
        assertNotNull(current, "The read-only QA schema must have a current Flyway version.");
        assertNotNull(current.getVersion(), "The current Flyway migration must be versioned.");
        assertEquals(expectedVersion, current.getVersion().getVersion());
    }

    private static String requiredEnvironmentValue(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("Missing process-scoped read-only QA setting: " + name);
        }
        return value;
    }
}
