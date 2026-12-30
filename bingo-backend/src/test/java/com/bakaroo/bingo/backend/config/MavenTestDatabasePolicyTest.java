package com.bakaroo.bingo.backend.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

class MavenTestDatabasePolicyTest {

    @Test
    void acceptsOnlyLocalDisposableMavenSchemaAndDedicatedAccount() {
        MavenTestDatabasePolicy.Target target = MavenTestDatabasePolicy.validate(
                "jdbc:mysql://127.0.0.1:3306/bingo_qa_maven_test?createDatabaseIfNotExist=false",
                MavenTestDatabasePolicy.USERNAME, false);

        assertEquals("127.0.0.1", target.host());
        assertEquals(3306, target.port());
        assertEquals("bingo_qa_maven_test", target.schema());
        assertEquals("bingo_qa_maven_runner", target.username());
    }

    @Test
    void rejectsPersistentQaAndAndroidQaSchemas() {
        assertThrows(IllegalStateException.class, () -> validateSchema("bingo_qa"));
        assertThrows(IllegalStateException.class, () -> validateSchema("bingo_qa_test"));
    }

    @Test
    void rejectsRemoteHostWrongPortAndWrongAccount() {
        assertThrows(IllegalStateException.class, () -> MavenTestDatabasePolicy.validate(
                "jdbc:mysql://db.example.test:3306/bingo_qa_maven_test", MavenTestDatabasePolicy.USERNAME, false));
        assertThrows(IllegalStateException.class, () -> MavenTestDatabasePolicy.validate(
                "jdbc:mysql://127.0.0.1:3307/bingo_qa_maven_test", MavenTestDatabasePolicy.USERNAME, false));
        assertThrows(IllegalStateException.class, () -> MavenTestDatabasePolicy.validate(
                "jdbc:mysql://127.0.0.1:3306/bingo_qa_maven_test", "bingo_qa_runner", false));
    }

    @Test
    void acceptsAnExplicitlyApprovedDisposableInstancePort() {
        assertThrows(IllegalStateException.class, () -> MavenTestDatabasePolicy.validate(
                "jdbc:mysql://127.0.0.1:3307/bingo_qa_maven_test", MavenTestDatabasePolicy.USERNAME, false));

        MavenTestDatabasePolicy.Target target = MavenTestDatabasePolicy.validate(
                "jdbc:mysql://127.0.0.1:3307/bingo_qa_maven_test", MavenTestDatabasePolicy.USERNAME, true);

        assertEquals(3307, target.port());

        MavenTestDatabasePolicy.Target customPort = MavenTestDatabasePolicy.validate(
                "jdbc:mysql://127.0.0.1:3311/bingo_qa_maven_test", MavenTestDatabasePolicy.USERNAME, true, 3311);
        assertEquals(3311, customPort.port());
        assertThrows(IllegalStateException.class, () -> MavenTestDatabasePolicy.validate(
                "jdbc:mysql://127.0.0.1:3312/bingo_qa_maven_test", MavenTestDatabasePolicy.USERNAME, true, 3311));
    }

    @Test
    void refusesAutomaticDatabaseCreation() {
        assertThrows(IllegalStateException.class, () -> MavenTestDatabasePolicy.validate(
                "jdbc:mysql://localhost:3306/bingo_qa_maven_test?createDatabaseIfNotExist=true",
                MavenTestDatabasePolicy.USERNAME, false));
    }

    private void validateSchema(String schema) {
        MavenTestDatabasePolicy.validate(
                "jdbc:mysql://localhost:3306/" + schema, MavenTestDatabasePolicy.USERNAME, false);
    }
}
