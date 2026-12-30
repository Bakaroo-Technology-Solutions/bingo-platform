package com.bakaroo.bingo.backend.feature.auth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.bakaroo.bingo.backend.feature.user.entity.UserRole;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

class LegacyStaffAuthorizationArchitectureTest {
    private static final Pattern LEGACY_STAFF_AUTHORIZATION = Pattern.compile(
            "UserRole\\.(ADMIN|SUPPORT|LEDGER_APPLY)|ROLE_(ADMIN|SUPPORT)"
                    + "|hasRole\\s*\\(\\s*['\"](ADMIN|SUPPORT)['\"]");
    private static final Set<String> MIGRATION_COMPATIBILITY_CALLBACKS = Set.of(
            "V59MigrationSafetyCallback.java",
            "StaffRbacMigrationSafetyCallback.java");

    @Test
    void userRoleContainsOnlyPlayerAuthorization() {
        assertEquals(Set.of(UserRole.PLAYER), Set.of(UserRole.values()));
    }

    @Test
    void productionCodeUsesNoLegacyStaffAuthorizationOutsideMigrationCompatibility() throws IOException {
        List<String> violations = new ArrayList<>();
        Path sourceRoot = Path.of("src", "main", "java");

        try (Stream<Path> sourceFiles = Files.walk(sourceRoot)) {
            sourceFiles.filter(path -> path.toString().endsWith(".java"))
                    .filter(path -> !MIGRATION_COMPATIBILITY_CALLBACKS.contains(path.getFileName().toString()))
                    .forEach(path -> {
                        try {
                            List<String> lines = Files.readAllLines(path);
                            for (int line = 0; line < lines.size(); line++) {
                                if (LEGACY_STAFF_AUTHORIZATION.matcher(lines.get(line)).find()) {
                                    violations.add(path + ":" + (line + 1) + ": " + lines.get(line).trim());
                                }
                            }
                        } catch (IOException exception) {
                            throw new IllegalStateException("Unable to inspect production source " + path, exception);
                        }
                    });
        }

        assertTrue(violations.isEmpty(),
                () -> "Legacy staff authorization is only allowed in migration compatibility callbacks: "
                        + String.join("; ", violations));
    }
}
