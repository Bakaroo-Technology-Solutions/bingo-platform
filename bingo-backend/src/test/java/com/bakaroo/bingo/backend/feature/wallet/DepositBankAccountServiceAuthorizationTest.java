package com.bakaroo.bingo.backend.feature.wallet;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.bakaroo.bingo.backend.common.exception.ConflictException;
import com.bakaroo.bingo.backend.feature.audit.service.AuditLogService;
import com.bakaroo.bingo.backend.feature.auth.permission.StaffPermission;
import com.bakaroo.bingo.backend.feature.auth.service.BingoUserPrincipal;
import com.bakaroo.bingo.backend.feature.user.entity.User;
import com.bakaroo.bingo.backend.feature.wallet.dto.DepositBankAccountRequest;
import com.bakaroo.bingo.backend.feature.wallet.dto.ReceivingAccountCreateRequest;
import com.bakaroo.bingo.backend.feature.wallet.dto.TelebirrDepositAccountRequest;
import com.bakaroo.bingo.backend.feature.wallet.service.DepositBankAccountService;
import com.bakaroo.bingo.backend.feature.wallet.service.PaymentGatewayProviderCatalogService;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

class DepositBankAccountServiceAuthorizationTest {
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final AuditLogService audit = mock(AuditLogService.class);
    private final PaymentGatewayProviderCatalogService providers = mock(PaymentGatewayProviderCatalogService.class);
    private final DepositBankAccountService service = new DepositBankAccountService(jdbc, "", audit, providers);
    private final User managerOnly = mock(User.class);
    private final BingoUserPrincipal principal = mock(BingoUserPrincipal.class);

    @Test
    void receivingAccountCreationAndActivationRequireExplicitActivationPermission() {
        when(principal.getUser()).thenReturn(managerOnly);
        when(managerOnly.isActive()).thenReturn(true);
        when(managerOnly.hasStaffPermission(StaffPermission.GATEWAY_RECEIVING_ACCOUNT_MANAGE)).thenReturn(true);
        when(managerOnly.hasStaffPermission(StaffPermission.GATEWAY_RECEIVING_ACCOUNT_ACTIVATE)).thenReturn(false);

        assertThrows(ConflictException.class, () -> service.create(principal,
                new DepositBankAccountRequest("Test Bank", "1234 5678", "Sunset Bingo", "ETB")));
        assertThrows(ConflictException.class, () -> service.createTelebirrRecipient(principal,
                new TelebirrDepositAccountRequest("Sunset Bingo", "0914708903")));
        assertThrows(ConflictException.class, () -> service.createManaged(principal,
                new ReceivingAccountCreateRequest("TELEBIRR", "MERCHANT", "Sunset Bingo",
                        "0914708903", "ETB", "test account", true, true, false, "approved setup")));
        assertThrows(ConflictException.class,
                () -> service.updatePlayerDepositEligibility(principal, 1L, true));

        verifyNoInteractions(jdbc, audit, providers);
    }
}
