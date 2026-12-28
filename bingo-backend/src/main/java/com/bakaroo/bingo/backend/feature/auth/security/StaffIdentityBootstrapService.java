package com.bakaroo.bingo.backend.feature.auth.security;

import com.bakaroo.bingo.backend.feature.auth.permission.StaffRole;
import com.bakaroo.bingo.backend.feature.auth.permission.StaffRoleRepository;
import com.bakaroo.bingo.backend.feature.auth.permission.StaffRoleTemplate;
import com.bakaroo.bingo.backend.feature.user.entity.AccountStatus;
import com.bakaroo.bingo.backend.feature.user.entity.User;
import com.bakaroo.bingo.backend.feature.user.entity.UserIdentityType;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;

@Service
public class StaffIdentityBootstrapService {
    private final StaffRoleRepository staffRoles;

    public StaffIdentityBootstrapService(StaffRoleRepository staffRoles) {
        this.staffRoles = staffRoles;
    }

    public void assignSystemAdmin(User user) {
        Objects.requireNonNull(user, "user");
        if (user.getIdentityType() != UserIdentityType.STAFF
                || (user.getStatus() != AccountStatus.PENDING && user.getStatus() != AccountStatus.ACTIVE)) {
            throw new IllegalStateException(
                    "Staff bootstrap cannot promote a non-staff, suspended, or disabled identity.");
        }
        StaffRole systemAdmin = requireSystemAdminTemplate();
        user.setIdentityType(UserIdentityType.STAFF);
        user.setRoles(Set.of());
        user.replaceStaffRoles(Set.of(systemAdmin));
    }

    /** Restores the bootstrap grant without discarding any other valid staff assignments. */
    public boolean ensureSystemAdminAssignment(User user) {
        Objects.requireNonNull(user, "user");
        if (user.getIdentityType() != UserIdentityType.STAFF
                || (user.getStatus() != AccountStatus.PENDING && user.getStatus() != AccountStatus.ACTIVE)) {
            throw new IllegalStateException(
                    "Only an active or pending staff bootstrap identity can receive SYSTEM_ADMIN.");
        }
        if (user.getStaffRoleKeys().contains(StaffRoleTemplate.SYSTEM_ADMIN.name())) {
            return false;
        }
        StaffRole systemAdmin = requireSystemAdminTemplate();
        Set<StaffRole> assignments = new LinkedHashSet<>(user.getStaffRoles());
        assignments.add(systemAdmin);
        user.replaceStaffRoles(assignments);
        return true;
    }

    public StaffRole requireSystemAdminTemplate() {
        StaffRole systemAdmin = staffRoles.findById(StaffRoleTemplate.SYSTEM_ADMIN.name())
                .filter(StaffRole::isActive)
                .filter(StaffRole::isSystemProtected)
                .orElseThrow(() -> new IllegalStateException(
                        "The active protected SYSTEM_ADMIN role must be seeded before staff bootstrap."));
        if (!systemAdmin.getPermissions().equals(StaffRoleTemplate.SYSTEM_ADMIN.permissions())) {
            Set<String> actual = systemAdmin.getPermissions().stream()
                    .map(Enum::name)
                    .collect(Collectors.toUnmodifiableSet());
            Set<String> expected = StaffRoleTemplate.SYSTEM_ADMIN.permissions().stream()
                    .map(Enum::name)
                    .collect(Collectors.toUnmodifiableSet());
            throw new IllegalStateException("SYSTEM_ADMIN permission mappings differ from the protected template; "
                    + "expected=" + expected.size() + ", actual=" + actual.size());
        }
        return systemAdmin;
    }
}
