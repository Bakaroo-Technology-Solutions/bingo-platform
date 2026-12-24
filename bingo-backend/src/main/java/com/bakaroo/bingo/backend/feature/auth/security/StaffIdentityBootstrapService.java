package com.bakaroo.bingo.backend.feature.auth.security;

import com.bakaroo.bingo.backend.feature.auth.permission.StaffRole;
import com.bakaroo.bingo.backend.feature.auth.permission.StaffRoleRepository;
import com.bakaroo.bingo.backend.feature.user.entity.User;
import com.bakaroo.bingo.backend.feature.user.entity.UserIdentityType;
import java.util.Objects;
import java.util.Set;
import org.springframework.stereotype.Service;

@Service
public class StaffIdentityBootstrapService {
    private final StaffRoleRepository staffRoles;

    public StaffIdentityBootstrapService(StaffRoleRepository staffRoles) {
        this.staffRoles = staffRoles;
    }

    public void assignSystemAdmin(User user) {
        Objects.requireNonNull(user, "user");
        if (user.getIdentityType() != UserIdentityType.STAFF) {
            throw new IllegalStateException("Staff bootstrap cannot promote a non-staff identity.");
        }
        StaffRole systemAdmin = staffRoles.findById("SYSTEM_ADMIN")
                .filter(StaffRole::isActive)
                .orElseThrow(() -> new IllegalStateException(
                        "The active SYSTEM_ADMIN role must be seeded before staff bootstrap."));
        user.setIdentityType(UserIdentityType.STAFF);
        user.setRoles(Set.of());
        user.replaceStaffRoles(Set.of(systemAdmin));
    }
}
