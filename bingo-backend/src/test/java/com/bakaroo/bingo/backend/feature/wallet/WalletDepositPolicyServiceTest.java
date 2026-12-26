package com.bakaroo.bingo.backend.feature.wallet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.bakaroo.bingo.backend.common.idempotency.IdempotencyService;
import com.bakaroo.bingo.backend.common.request.RequestHashService;
import com.bakaroo.bingo.backend.feature.auth.service.TransactionalStaffAuthorizationService;
import com.bakaroo.bingo.backend.feature.wallet.config.WalletProperties;
import com.bakaroo.bingo.backend.feature.wallet.entity.WalletDepositPolicy;
import com.bakaroo.bingo.backend.feature.wallet.repository.WalletDepositPolicyRepository;
import com.bakaroo.bingo.backend.feature.wallet.service.WalletDepositPolicyService;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class WalletDepositPolicyServiceTest {
    @Test
    void exposesDeploymentFallbackAsTwoDecimalString() {
        WalletDepositPolicyRepository repository = mock(WalletDepositPolicyRepository.class);
        WalletProperties properties = new WalletProperties(
                "ETB", BigDecimal.ONE, "TELEBIRR", null, "Deposit instructions", new BigDecimal("1000.0"));
        when(repository.findFirstByEffectiveFromLessThanEqualOrderByEffectiveFromDescIdDesc(any(Instant.class)))
                .thenReturn(Optional.empty());
        var service = new WalletDepositPolicyService(
                repository,
                properties,
                mock(IdempotencyService.class),
                mock(RequestHashService.class),
                mock(TransactionalStaffAuthorizationService.class));

        assertEquals("1000.00", service.currentPolicy().maximumAmount());
    }

    @Test
    void usesDeploymentMaximumUntilAnAdminPolicyIsEffective() {
        WalletDepositPolicyRepository repository = mock(WalletDepositPolicyRepository.class);
        WalletProperties properties = new WalletProperties(
                "ETB", BigDecimal.ONE, "TELEBIRR", null, "Deposit instructions", new BigDecimal("10000.00"));
        var service = new WalletDepositPolicyService(
                repository,
                properties,
                mock(IdempotencyService.class),
                mock(RequestHashService.class),
                mock(TransactionalStaffAuthorizationService.class));
        WalletDepositPolicy policy = WalletDepositPolicy.create(
                new BigDecimal("25000.00"),
                "ETB",
                Instant.now(),
                null,
                "Admin override",
                Instant.now());
        when(repository.findFirstByEffectiveFromLessThanEqualOrderByEffectiveFromDescIdDesc(any(Instant.class)))
                .thenReturn(Optional.empty(), Optional.of(policy));

        assertEquals(new BigDecimal("10000.00"), service.currentMaximumAmount());
        assertEquals(new BigDecimal("25000.00"), service.currentMaximumAmount());
    }
}
