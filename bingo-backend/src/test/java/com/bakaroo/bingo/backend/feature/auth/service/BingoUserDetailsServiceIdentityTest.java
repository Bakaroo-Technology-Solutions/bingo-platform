package com.bakaroo.bingo.backend.feature.auth.service;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.bakaroo.bingo.backend.feature.user.entity.AccountStatus;
import com.bakaroo.bingo.backend.feature.user.entity.User;
import com.bakaroo.bingo.backend.feature.user.entity.UserIdentityType;
import com.bakaroo.bingo.backend.feature.user.entity.UserRole;
import com.bakaroo.bingo.backend.feature.user.repository.UserRepository;
import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.userdetails.UsernameNotFoundException;

class BingoUserDetailsServiceIdentityTest {

    @Test
    void playerAuthenticationDoesNotLoadMigrationHoldWithLegacyPlayerRole() {
        UserRepository users = mock(UserRepository.class);
        var phoneNormalizer = new EthiopianPhoneNormalizer();
        var service = new BingoUserDetailsService(users, phoneNormalizer);
        User held = User.create("251911000041", "Held", "hash", AccountStatus.ACTIVE,
                UserIdentityType.MIGRATION_HOLD, Set.of(UserRole.PLAYER), Instant.parse("2026-01-01T00:00:00Z"));
        when(users.findByNormalizedPhoneAndIdentityType("251911000041", UserIdentityType.PLAYER))
                .thenReturn(Optional.of(held));

        assertThrows(UsernameNotFoundException.class, () -> service.loadUserByUsername("0911000041"));

        verify(users).findByNormalizedPhoneAndIdentityType("251911000041", UserIdentityType.PLAYER);
    }

    @Test
    void staffEmailCannotBeUsedWithThePlayerAuthenticationProvider() {
        UserRepository users = mock(UserRepository.class);
        var service = new BingoUserDetailsService(users, new EthiopianPhoneNormalizer());
        User staff = User.create(null, "Staff", "hash", AccountStatus.ACTIVE,
                UserIdentityType.STAFF, Set.of(), Instant.parse("2026-01-01T00:00:00Z"));
        staff.setEmail("staff@example.com");
        when(users.findByEmailIgnoreCase("staff@example.com")).thenReturn(Optional.of(staff));

        assertThrows(UsernameNotFoundException.class, () -> service.loadUserByUsername("staff@example.com"));
    }
}
