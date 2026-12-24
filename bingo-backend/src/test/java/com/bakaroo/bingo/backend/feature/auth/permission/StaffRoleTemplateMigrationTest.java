package com.bakaroo.bingo.backend.feature.auth.permission;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

class StaffRoleTemplateMigrationTest {
    private static final Pattern CATALOG_ROW =
            Pattern.compile("\\('([A-Z_]+)', '[^']+', '[^']+', (?:true|false)\\)");
    private static final Pattern ROLE_PERMISSION_ROW =
            Pattern.compile("\\('([A-Z_]+)', '([A-Z_]+)'\\)");

    @Test
    void migrationPermissionCatalogAndRoleMappingsMatchJavaTemplates() throws IOException {
        String migration = readMigration("V152__introduce_staff_permission_roles.sql")
                + readMigration("V154__add_dashboard_system_health_permission.sql")
                + readMigration("V155__grant_report_view_to_operational_roles.sql");

        Set<String> migrationPermissions = capture(migration, CATALOG_ROW, 1);
        Set<String> javaPermissions = Arrays.stream(StaffPermission.values())
                .map(Enum::name)
                .collect(Collectors.toSet());
        assertThat(migrationPermissions).isEqualTo(javaPermissions);

        Set<String> migrationMappings = captureRows(migration, ROLE_PERMISSION_ROW).stream()
                .map(row -> row.roleKey() + ":" + row.permissionKey())
                .collect(Collectors.toSet());
        Set<String> javaMappings = Arrays.stream(StaffRoleTemplate.values())
                .flatMap(role -> role.permissions().stream().map(permission -> role.name() + ":" + permission.name()))
                .collect(Collectors.toSet());

        assertThat(migrationMappings).isEqualTo(javaMappings);
    }

    private String readMigration(String name) throws IOException {
        try (var stream = getClass().getClassLoader()
                .getResourceAsStream("db/migration/common/" + name)) {
            assertThat(stream).as("RBAC migration resource " + name).isNotNull();
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static Set<String> capture(String sql, Pattern pattern, int group) {
        Matcher matcher = pattern.matcher(sql);
        Set<String> values = new HashSet<>();
        while (matcher.find()) {
            values.add(matcher.group(group));
        }
        return values;
    }

    private static Set<RolePermission> captureRows(String sql, Pattern pattern) {
        Matcher matcher = pattern.matcher(sql);
        Set<RolePermission> rows = new HashSet<>();
        while (matcher.find()) {
            rows.add(new RolePermission(matcher.group(1), matcher.group(2)));
        }
        return rows;
    }

    private record RolePermission(String roleKey, String permissionKey) {
    }
}
