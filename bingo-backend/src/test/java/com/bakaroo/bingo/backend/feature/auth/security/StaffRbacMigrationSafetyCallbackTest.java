package com.bakaroo.bingo.backend.feature.auth.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.bakaroo.bingo.backend.feature.auth.permission.StaffPermission;
import com.bakaroo.bingo.backend.feature.auth.permission.StaffRoleTemplate;
import java.util.Arrays;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import org.flywaydb.core.api.MigrationInfo;
import org.flywaydb.core.api.MigrationVersion;
import org.flywaydb.core.api.callback.Context;
import org.flywaydb.core.api.callback.Event;
import org.junit.jupiter.api.Test;

class StaffRbacMigrationSafetyCallbackTest {
    private final StaffRbacMigrationSafetyCallback callback = new StaffRbacMigrationSafetyCallback(true);

    @Test
    void registersPreflightAndPostValidationForStaffRbacMigrations() {
        for (String version : Set.of("156", "158", "160", "162", "164", "165", "166", "167", "168")) {
            assertThat(callback.supports(Event.BEFORE_EACH_MIGRATE, context(version))).isTrue();
        }
        for (String version : Set.of("158", "160", "162", "164", "165", "166", "167", "168")) {
            assertThat(callback.supports(Event.AFTER_EACH_MIGRATE, context(version))).isTrue();
        }
        assertThat(callback.supports(Event.BEFORE_EACH_MIGRATE, context("163"))).isFalse();
        assertThat(callback.supports(Event.AFTER_EACH_MIGRATE, context("163"))).isFalse();
    }

    @Test
    void currentCatalogIsVersionedSeparatelyFromTheFrozenV160Snapshot() {
        Set<String> permissions = Arrays.stream(StaffPermission.values())
                .map(Enum::name)
                .collect(Collectors.toCollection(TreeSet::new));
        Set<String> protectedRoles = Arrays.stream(StaffRoleTemplate.values())
                .map(Enum::name)
                .collect(Collectors.toCollection(TreeSet::new));
        Set<String> mappings = Arrays.stream(StaffRoleTemplate.values())
                .flatMap(role -> role.permissions().stream()
                        .map(permission -> role.name() + ":" + permission.name()))
                .collect(Collectors.toCollection(TreeSet::new));

        assertThat(StaffRbacMigrationSafetyCallback.fingerprint(permissions))
                .isEqualTo("ed7e341553821039352850c43813a9f76facc1cbd4a1c16d1bb36c33c824c1c4");
        assertThat(StaffRbacMigrationSafetyCallback.fingerprint(protectedRoles))
                .isNotEqualTo("57c7a08ecf14ce5ef3c0f10a8993347e67e091877c82ac4ab21c8c2ac6a58cfa");
        assertThat(StaffRbacMigrationSafetyCallback.fingerprint(mappings))
                .isNotEqualTo("e31e76bcb4d981d6ba30d825e34492ce32669d11365a944454ab85a24f47f605");
        assertThat(StaffRoleTemplate.values()).hasSize(8);
        assertThat(StaffRoleTemplate.SYSTEM_ADMIN.permissions())
                .hasSizeLessThan(StaffPermission.values().length);
    }

    @Test
    void ledgerBackfillPermissionsAreInheritedOnlyFromTheStandardFinanceRoles() {
        assertThat(StaffRoleTemplate.FINANCE_OFFICER.permissions())
                .contains(
                        StaffPermission.FINANCE_LEDGER_VIEW,
                        StaffPermission.FINANCE_LEDGER_BACKFILL_PREVIEW,
                        StaffPermission.FINANCE_LEDGER_BACKFILL_PREPARE,
                        StaffPermission.FINANCE_LEDGER_BACKFILL_EXECUTE)
                .doesNotContain(StaffPermission.FINANCE_LEDGER_BACKFILL_APPROVE);
        assertThat(StaffRoleTemplate.FINANCE_MANAGER.permissions())
                .contains(
                        StaffPermission.FINANCE_LEDGER_VIEW,
                        StaffPermission.FINANCE_LEDGER_BACKFILL_APPROVE,
                        StaffPermission.ADMIN_AUDIT_VIEW)
                .doesNotContain(
                        StaffPermission.FINANCE_LEDGER_BACKFILL_PREVIEW,
                        StaffPermission.FINANCE_LEDGER_BACKFILL_PREPARE,
                        StaffPermission.FINANCE_LEDGER_BACKFILL_EXECUTE);
        assertThat(StaffRoleTemplate.AUDITOR.permissions())
                .contains(
                        StaffPermission.FINANCE_LEDGER_VIEW,
                        StaffPermission.GATEWAY_RECONCILIATION_VIEW,
                        StaffPermission.ADMIN_AUDIT_VIEW)
                .doesNotContain(
                        StaffPermission.FINANCE_LEDGER_BACKFILL_PREVIEW,
                        StaffPermission.FINANCE_LEDGER_BACKFILL_PREPARE,
                        StaffPermission.FINANCE_LEDGER_BACKFILL_APPROVE,
                        StaffPermission.FINANCE_LEDGER_BACKFILL_EXECUTE);
        assertThat(StaffRoleTemplate.SYSTEM_ADMIN.permissions())
                .doesNotContain(
                        StaffPermission.FINANCE_LEDGER_BACKFILL_PREVIEW,
                        StaffPermission.FINANCE_LEDGER_BACKFILL_PREPARE,
                        StaffPermission.FINANCE_LEDGER_BACKFILL_APPROVE,
                        StaffPermission.FINANCE_LEDGER_BACKFILL_EXECUTE);
    }

    private static Context context(String version) {
        Context context = mock(Context.class);
        MigrationInfo migration = mock(MigrationInfo.class);
        when(context.getMigrationInfo()).thenReturn(migration);
        when(migration.getVersion()).thenReturn(MigrationVersion.fromVersion(version));
        return context;
    }
}
