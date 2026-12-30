package com.bakaroo.bingo.backend.feature.game;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.bakaroo.bingo.backend.common.exception.NotFoundException;
import com.bakaroo.bingo.backend.feature.game.repository.TicketRepository;
import com.bakaroo.bingo.backend.feature.game.repository.WinClaimRepository;
import com.bakaroo.bingo.backend.feature.game.service.BingoGameService;
import com.bakaroo.bingo.backend.feature.user.entity.AccountStatus;
import com.bakaroo.bingo.backend.feature.user.entity.User;
import com.bakaroo.bingo.backend.feature.user.entity.UserIdentityType;
import com.bakaroo.bingo.backend.feature.user.entity.UserRole;
import com.bakaroo.bingo.backend.feature.user.repository.UserRepository;
import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;

class BingoGamePlayerIdentityBoundaryTest {

    @Test
    void adminPlayerTicketAndClaimLookupsRejectMigrationHoldWithLegacyPlayerRole() {
        UserRepository users = mock(UserRepository.class);
        TicketRepository tickets = mock(TicketRepository.class);
        WinClaimRepository claims = mock(WinClaimRepository.class);
        var service = new BingoGameService(null, null, tickets, null, claims, null, users, null, null, null, null,
                null, null, null, null, null, null, null, null, null, null, null,
                mock(PlatformTransactionManager.class), null, null, null, null, null, null, null, null, null,
                mock(com.bakaroo.bingo.backend.feature.auth.service.TransactionalStaffAuthorizationService.class));
        User held = User.create("251911000033", "Held", "hash", AccountStatus.ACTIVE,
                UserIdentityType.MIGRATION_HOLD, Set.of(UserRole.PLAYER), Instant.parse("2026-01-01T00:00:00Z"));
        ReflectionTestUtils.setField(held, "id", 33L);
        when(users.findById(33L)).thenReturn(Optional.of(held));
        var pageable = PageRequest.of(0, 20);

        assertThatThrownBy(() -> service.getAdminPlayerTickets(33L, pageable))
                .isInstanceOf(NotFoundException.class)
                .hasMessageContaining("Player account not found");
        assertThatThrownBy(() -> service.getAdminPlayerWinClaims(33L, pageable))
                .isInstanceOf(NotFoundException.class)
                .hasMessageContaining("Player account not found");

        verify(tickets, never()).findByOwnerIdOrderByPurchasedAtDesc(33L, pageable);
        verify(claims, never()).findByClaimantIdOrderByCreatedAtDesc(33L, pageable);
    }
}
