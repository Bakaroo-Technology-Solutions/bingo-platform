package com.bakaroo.bingo.backend;

import com.bakaroo.bingo.backend.feature.auth.service.EthiopianPhoneNormalizer;
import com.bakaroo.bingo.backend.feature.auth.service.JwtService;
import com.bakaroo.bingo.backend.feature.auth.permission.StaffRoleRepository;
import com.bakaroo.bingo.backend.feature.user.entity.AccountStatus;
import com.bakaroo.bingo.backend.feature.user.entity.User;
import com.bakaroo.bingo.backend.feature.user.entity.UserIdentityType;
import com.bakaroo.bingo.backend.feature.user.entity.UserRole;
import com.bakaroo.bingo.backend.feature.user.repository.UserRepository;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import org.springframework.security.crypto.password.PasswordEncoder;

/** Creates throwaway users with real JWTs so MockMvc tests exercise the production security chain. */
public final class TestUserTokens {
    private final UserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final EthiopianPhoneNormalizer phoneNormalizer;
    private final JwtService jwtService;
    private final StaffRoleRepository staffRoles;
    private final List<Long> createdIds = new ArrayList<>();

    public TestUserTokens(UserRepository users, PasswordEncoder passwordEncoder,
            EthiopianPhoneNormalizer phoneNormalizer, JwtService jwtService, StaffRoleRepository staffRoles) {
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.phoneNormalizer = phoneNormalizer;
        this.jwtService = jwtService;
        this.staffRoles = staffRoles;
    }

    public String bearerFor(UserRole role) {
        if (role != UserRole.PLAYER) {
            throw new IllegalArgumentException("Only player identity roles belong in user_roles.");
        }
        return bearerForPlayer();
    }

    public String bearerForPlayer() {
        return bearerFor(UserIdentityType.PLAYER, Set.of(UserRole.PLAYER), Set.of());
    }

    public String bearerForStaffRole(String roleKey) {
        return bearerFor(UserIdentityType.STAFF, Set.of(), Set.of(roleKey));
    }

    public String bearerForStaffRoles(Set<String> roleKeys) {
        return bearerFor(UserIdentityType.STAFF, Set.of(), roleKeys);
    }

    private String bearerFor(UserIdentityType identityType, Set<UserRole> roles, Set<String> roleKeys) {
        String phone = "091" + String.format("%07d", ThreadLocalRandom.current().nextInt(10_000_000));
        User user = User.create(phoneNormalizer.normalize(phone), "Token Test User",
                passwordEncoder.encode("TestPass123!"), AccountStatus.ACTIVE, identityType, roles, Instant.now());
        if (identityType == UserIdentityType.PLAYER) {
            user.startPlayerSession(jwtService.newPlayerSessionId(), jwtService.tokenExpiresAt());
        } else if (!roleKeys.isEmpty()) {
            user.replaceStaffRoles(Set.copyOf(staffRoles.findAllById(roleKeys)));
        }
        user = users.save(user);
        createdIds.add(user.getId());
        return "Bearer " + jwtService.generateToken(user, user.getActivePlayerSessionId());
    }

    public void cleanUp() {
        if (!createdIds.isEmpty()) {
            users.deleteAllByIdInBatch(createdIds);
            createdIds.clear();
        }
    }
}
