package com.bakaroo.bingo.backend;

import com.bakaroo.bingo.backend.feature.auth.service.EthiopianPhoneNormalizer;
import com.bakaroo.bingo.backend.feature.auth.service.JwtService;
import com.bakaroo.bingo.backend.feature.auth.permission.StaffRoleRepository;
import com.bakaroo.bingo.backend.feature.user.entity.AccountStatus;
import com.bakaroo.bingo.backend.feature.user.entity.User;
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
        String phone = "091" + String.format("%07d", ThreadLocalRandom.current().nextInt(10_000_000));
        User user = User.create(phoneNormalizer.normalize(phone), "Token Test User",
                passwordEncoder.encode("TestPass123!"), AccountStatus.ACTIVE, Set.of(role), Instant.now());
        if (role == UserRole.PLAYER) {
            user.startPlayerSession(jwtService.newPlayerSessionId(), jwtService.tokenExpiresAt());
        } else {
            String roleKey = role == UserRole.ADMIN ? "SYSTEM_ADMIN" : "CUSTOMER_SUPPORT";
            user.replaceStaffRoles(Set.copyOf(staffRoles.findAllById(Set.of(roleKey))));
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
