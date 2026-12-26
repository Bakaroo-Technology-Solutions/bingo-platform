package com.bakaroo.bingo.backend.feature.auth.permission;

import com.bakaroo.bingo.backend.feature.user.entity.UserIdentityType;

import com.bakaroo.bingo.backend.feature.auth.permission.StaffRoleTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.bakaroo.bingo.backend.feature.auth.service.BingoUserPrincipal;
import com.bakaroo.bingo.backend.feature.user.entity.AccountStatus;
import com.bakaroo.bingo.backend.feature.user.entity.User;
import com.bakaroo.bingo.backend.feature.user.entity.UserRole;
import java.time.Instant;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;

class StaffPermissionAuthorizationTest {
    @Test
    void legacyStaffRoleDoesNotGrantStaffPermissionsAndAssignmentRevokesTokens() {
        User user = User.create("+251911000000", "Finance staff", "hash", AccountStatus.ACTIVE,        UserIdentityType.STAFF,
        Set.of(), Instant.now());
        BingoUserPrincipal principal = new BingoUserPrincipal(user);

        assertThatThrownBy(() -> principal.requirePermission("FINANCE_DEPOSIT_CONFIRM"))
                .isInstanceOf(AccessDeniedException.class);

        StaffRole approver = new StaffRole("FINANCE_APPROVER", "Finance approver", "Approval", true,
                Set.of(StaffPermission.FINANCE_DEPOSIT_CONFIRM), Instant.now());
        user.replaceStaffRoles(Set.of(approver));

        assertThat(user.getSecurityTokenVersion()).isEqualTo(1);
        assertThat(principal.getEffectivePermissions()).containsExactly("FINANCE_DEPOSIT_CONFIRM");
        principal.requirePermission("FINANCE_DEPOSIT_CONFIRM");
        assertThatThrownBy(() -> principal.requirePermission("FINANCE_DEPOSIT_APPROVAL_PREPARE"))
                .isInstanceOf(AccessDeniedException.class);

        approver.deactivate(Instant.now());
        assertThat(principal.getEffectivePermissions()).isEmpty();
        assertThatThrownBy(() -> principal.requirePermission("FINANCE_DEPOSIT_CONFIRM"))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void playerCannotUseStaffPermissionEvenWhenRoleDataIsPresent() {
        User user = User.create("+251911000001", "Player", "hash", AccountStatus.ACTIVE, UserIdentityType.PLAYER,
        Set.of(UserRole.PLAYER), Instant.now());
        user.replaceStaffRoles(Set.of(new StaffRole("FINANCE_APPROVER", "Finance approver", "Approval", true,
                Set.of(StaffPermission.FINANCE_DEPOSIT_CONFIRM), Instant.now())));

        assertThatThrownBy(() -> new BingoUserPrincipal(user).requirePermission("FINANCE_DEPOSIT_CONFIRM"))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void activeRolePermissionsAreUnionedWithoutDuplicatesAndRemovedWithTheirRole() {
        User user = User.create("+251911000002", "Finance staff", "hash", AccountStatus.ACTIVE,
                UserIdentityType.STAFF, Set.of(), Instant.now());
        StaffRole officer = new StaffRole("FINANCE_OFFICER", "Finance officer", "Preparation", true,
                Set.of(StaffPermission.FINANCE_LEDGER_VIEW,
                        StaffPermission.FINANCE_LEDGER_BACKFILL_PREPARE,
                        StaffPermission.REPORT_VIEW), Instant.now());
        StaffRole manager = new StaffRole("FINANCE_MANAGER", "Finance manager", "Approval", true,
                Set.of(StaffPermission.FINANCE_LEDGER_VIEW,
                        StaffPermission.FINANCE_LEDGER_BACKFILL_APPROVE,
                        StaffPermission.REPORT_VIEW), Instant.now());

        user.replaceStaffRoles(Set.of(officer, manager));
        Set<String> effective = user.getEffectiveStaffPermissions();
        assertThat(effective).contains(
                "FINANCE_LEDGER_VIEW",
                "FINANCE_LEDGER_BACKFILL_PREPARE",
                "FINANCE_LEDGER_BACKFILL_APPROVE",
                "REPORT_VIEW");
        assertThat(effective.stream().filter("FINANCE_LEDGER_VIEW"::equals)).hasSize(1);

        user.replaceStaffRoles(Set.of(officer));
        assertThat(user.getEffectiveStaffPermissions())
                .contains("FINANCE_LEDGER_BACKFILL_PREPARE")
                .doesNotContain("FINANCE_LEDGER_BACKFILL_APPROVE");
        assertThat(user.getSecurityTokenVersion()).isEqualTo(2);
    }
}
