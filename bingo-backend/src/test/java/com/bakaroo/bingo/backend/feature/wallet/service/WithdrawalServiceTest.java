package com.bakaroo.bingo.backend.feature.wallet.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.bakaroo.bingo.backend.common.idempotency.IdempotencyService;
import com.bakaroo.bingo.backend.common.idempotency.IdempotentResult;
import com.bakaroo.bingo.backend.common.request.RequestHashService;
import com.bakaroo.bingo.backend.feature.accounting.service.FinancialLedgerService;
import com.bakaroo.bingo.backend.feature.auth.service.BingoUserPrincipal;
import com.bakaroo.bingo.backend.feature.auth.service.TransactionalStaffAuthorizationService;
import com.bakaroo.bingo.backend.feature.notification.service.NotificationEventService;
import com.bakaroo.bingo.backend.feature.user.entity.User;
import com.bakaroo.bingo.backend.feature.user.entity.UserRole;
import com.bakaroo.bingo.backend.feature.wallet.config.WalletProperties;
import com.bakaroo.bingo.backend.feature.wallet.dto.WithdrawalRequestDto;
import com.bakaroo.bingo.backend.feature.wallet.dto.WithdrawalResponse;
import com.bakaroo.bingo.backend.feature.wallet.repository.WalletRepository;
import com.bakaroo.bingo.backend.feature.wallet.repository.WalletTransactionRepository;
import com.bakaroo.bingo.backend.feature.wallet.repository.WithdrawalRequestRepository;
import com.bakaroo.bingo.backend.feature.wallet.repository.WithdrawalTransferReferenceReservationRepository;
import com.bakaroo.bingo.backend.feature.wallet.repository.WalletWithdrawalPolicyRepository;
import java.math.BigDecimal;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class WithdrawalServiceTest {

    @Test
    void successfulIdempotentReplayDoesNotReadMutableWithdrawalPolicies() {
        WithdrawalRequestRepository requests = mock(WithdrawalRequestRepository.class);
        WalletRepository wallets = mock(WalletRepository.class);
        WalletTransactionRepository transactions = mock(WalletTransactionRepository.class);
        IdempotencyService idempotency = mock(IdempotencyService.class);
        RequestHashService hashes = mock(RequestHashService.class);
        WithdrawalTransferReferenceReservationRepository referenceReservations =
                mock(WithdrawalTransferReferenceReservationRepository.class);
        WithdrawalReferenceNormalizer referenceNormalizer = mock(WithdrawalReferenceNormalizer.class);
        WalletWithdrawalPolicyRepository policies = mock(WalletWithdrawalPolicyRepository.class);
        FinancialLedgerService financialLedger = mock(FinancialLedgerService.class);
        NotificationEventService notificationEvents = mock(NotificationEventService.class);
        var properties = new WalletProperties("ETB", BigDecimal.ONE, "TELEBIRR", null, "Test instructions");
        var service = new WithdrawalService(requests, wallets, transactions, properties, idempotency, hashes,
                referenceReservations, referenceNormalizer, policies, financialLedger, notificationEvents,
                mock(TransactionalStaffAuthorizationService.class));
        User player = mock(User.class);
        Long playerId = 42L;
        when(player.getId()).thenReturn(playerId);
        when(player.isPlayerIdentity()).thenReturn(true);
        when(player.isPlayerIdentity()).thenReturn(true);
        var request = new WithdrawalRequestDto(new BigDecimal("40.00"), "ETB", "TELEBIRR",
                "Player", "251911000102", null, null);
        var original = new WithdrawalResponse(1L, "original-operation", 42L, null, null,
                new BigDecimal("40.00"), "ETB", "TELEBIRR", "Player", "251911000102",
                null, null, "PENDING", Instant.EPOCH, null, null, null, null, null, null,
                null, null, null, null);
        when(hashes.hash("POST", "/api/v1/wallet/withdrawals", request)).thenReturn("request-hash");
        doReturn(new IdempotentResult<>(HttpStatus.CREATED.value(), original))
                .when(idempotency)
                .execute(eq(playerId), eq("withdrawal-key"), eq("request-hash"), anyString(),
                        eq(HttpStatus.CREATED.value()), eq(WithdrawalResponse.class), any());

        var result = service.submit(new BingoUserPrincipal(player), request, "withdrawal-key");

        assertEquals(HttpStatus.CREATED.value(), result.statusCode());
        assertSame(original, result.body());
        verify(idempotency).execute(eq(playerId), eq("withdrawal-key"), eq("request-hash"), anyString(),
                eq(HttpStatus.CREATED.value()), eq(WithdrawalResponse.class), any());
        verifyNoInteractions(requests, wallets, transactions, referenceReservations, referenceNormalizer,
                policies, financialLedger, notificationEvents);
    }
}
