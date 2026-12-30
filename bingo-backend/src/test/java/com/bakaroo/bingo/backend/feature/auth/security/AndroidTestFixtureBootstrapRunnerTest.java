package com.bakaroo.bingo.backend.feature.auth.security;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import org.junit.jupiter.api.Test;

class AndroidTestFixtureBootstrapRunnerTest {
    @Test
    void acceptsOnlyExactEscapedFunctionalSchemaGrant() {
        assertDoesNotThrow(() -> AndroidTestFixtureBootstrapRunner.verifySchemaScopedGrants(List.of(
                "GRANT USAGE ON *.* TO 'bingo_qa_test_runner'@'127.0.0.1'",
                "GRANT ALL PRIVILEGES ON `bingo\\_qa\\_test`.* TO 'bingo_qa_test_runner'@'127.0.0.1'")));
    }

    @Test
    void rejectsUnescapedCrossSchemaAndGrantOptionPrivileges() {
        assertRejected("GRANT ALL PRIVILEGES ON `bingo_qa_test`.* TO 'bingo_qa_test_runner'@'127.0.0.1'");
        assertRejected("GRANT ALL PRIVILEGES ON `bingo\\_qa`.* TO 'bingo_qa_test_runner'@'127.0.0.1'");
        assertRejected("GRANT ALL PRIVILEGES ON `bingo\\_qa\\_test`.* TO 'bingo_qa_test_runner'@'127.0.0.1' WITH GRANT OPTION");
    }

    private static void assertRejected(String schemaGrant) {
        assertThrows(IllegalStateException.class, () -> AndroidTestFixtureBootstrapRunner.verifySchemaScopedGrants(
                List.of(
                        "GRANT USAGE ON *.* TO 'bingo_qa_test_runner'@'127.0.0.1'",
                        schemaGrant)));
    }
}
