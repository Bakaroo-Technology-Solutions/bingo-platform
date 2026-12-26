package com.bakaroo.bingo.backend.feature.wallet;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.bakaroo.bingo.backend.common.exception.NotFoundException;
import com.bakaroo.bingo.backend.feature.user.entity.AccountStatus;
import com.bakaroo.bingo.backend.feature.user.entity.User;
import com.bakaroo.bingo.backend.feature.user.entity.UserIdentityType;
import com.bakaroo.bingo.backend.feature.user.entity.UserRole;
import com.bakaroo.bingo.backend.feature.user.repository.UserRepository;
import com.bakaroo.bingo.backend.feature.auth.service.TransactionalStaffAuthorizationService;
import com.bakaroo.bingo.backend.feature.wallet.service.LocalFinancialSimulationGuard;
import com.bakaroo.bingo.backend.feature.wallet.service.WalletAdjustmentService;
import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.util.ReflectionTestUtils;

class WalletAdjustmentIdentityBoundaryTest {

    @Test
    void playerAdjustmentHistoryRejectsMigrationHoldWithLegacyPlayerRoleBeforeQueryingLedger() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        UserRepository users = mock(UserRepository.class);
        WalletAdjustmentService service = new WalletAdjustmentService(jdbc, users, null, null,
                mock(LocalFinancialSimulationGuard.class), null, null, null, null,
                mock(TransactionalStaffAuthorizationService.class), false);

        User held = User.create("251911000034", "Held", "hash", AccountStatus.ACTIVE,
                UserIdentityType.MIGRATION_HOLD, Set.of(UserRole.PLAYER), Instant.parse("2026-01-01T00:00:00Z"));
        ReflectionTestUtils.setField(held, "id", 34L);
        when(users.findById(34L)).thenReturn(Optional.of(held));

        assertThatThrownBy(() -> service.history(34L))
                .isInstanceOf(NotFoundException.class)
                .hasMessageContaining("Player account not found");

        verifyNoInteractions(jdbc);
    }
}
