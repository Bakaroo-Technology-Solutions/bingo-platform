package com.bakaroo.bingo.backend.feature.wallet;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.bakaroo.bingo.backend.common.exception.NotFoundException;
import com.bakaroo.bingo.backend.feature.user.entity.AccountStatus;
import com.bakaroo.bingo.backend.feature.user.entity.User;
import com.bakaroo.bingo.backend.feature.user.entity.UserIdentityType;
import com.bakaroo.bingo.backend.feature.user.entity.UserRole;
import com.bakaroo.bingo.backend.feature.user.repository.UserRepository;
import com.bakaroo.bingo.backend.feature.wallet.repository.WalletTransactionRepository;
import com.bakaroo.bingo.backend.feature.wallet.service.WalletService;
import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.util.ReflectionTestUtils;

class WalletPlayerIdentityBoundaryTest {

    @Test
    void adminPlayerWalletLookupRejectsNonPlayerIdentityBeforeReadingTransactions() {
        UserRepository users = mock(UserRepository.class);
        WalletTransactionRepository transactions = mock(WalletTransactionRepository.class);
        WalletService service = new WalletService(null, transactions, null, users, null, null, null, null, null, null,
                null, null, null, null, null, null, null, false);

        User staffWithLegacyPlayerRole = User.create("251911000031", "Staff", "hash", AccountStatus.ACTIVE,
                UserIdentityType.PLAYER, Set.of(UserRole.PLAYER), Instant.parse("2026-01-01T00:00:00Z"));
        ReflectionTestUtils.setField(staffWithLegacyPlayerRole, "identityType", UserIdentityType.STAFF);
        ReflectionTestUtils.setField(staffWithLegacyPlayerRole, "id", 31L);
        when(users.findById(31L)).thenReturn(Optional.of(staffWithLegacyPlayerRole));

        assertThatThrownBy(() -> service.getAdminPlayerTransactions(31L, PageRequest.of(0, 20)))
                .isInstanceOf(NotFoundException.class)
                .hasMessageContaining("Player account not found");

        verify(transactions, never()).findByOwnerId(31L, PageRequest.of(0, 20));
    }

    @Test
    void adminPlayerWalletLookupRejectsMigrationHoldWithLegacyPlayerRole() {
        UserRepository users = mock(UserRepository.class);
        WalletTransactionRepository transactions = mock(WalletTransactionRepository.class);
        WalletService service = new WalletService(null, transactions, null, users, null, null, null, null, null, null,
                null, null, null, null, null, null, null, false);

        User held = User.create("251911000032", "Held", "hash", AccountStatus.ACTIVE,
                UserIdentityType.PLAYER, Set.of(UserRole.PLAYER), Instant.parse("2026-01-01T00:00:00Z"));
        ReflectionTestUtils.setField(held, "identityType", UserIdentityType.MIGRATION_HOLD);
        ReflectionTestUtils.setField(held, "id", 32L);
        when(users.findById(32L)).thenReturn(Optional.of(held));

        assertThatThrownBy(() -> service.getAdminPlayerTransactions(32L, PageRequest.of(0, 20)))
                .isInstanceOf(NotFoundException.class)
                .hasMessageContaining("Player account not found");

        verify(transactions, never()).findByOwnerId(32L, PageRequest.of(0, 20));
    }
}
