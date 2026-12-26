package com.bakaroo.bingo.backend.feature.wallet.controller;

import com.bakaroo.bingo.backend.feature.wallet.dto.DepositBankAccountRequest;
import com.bakaroo.bingo.backend.feature.wallet.dto.DepositBankAccountResponse;
import com.bakaroo.bingo.backend.feature.wallet.dto.ReceivingAccountCreateRequest;
import com.bakaroo.bingo.backend.feature.wallet.dto.ReceivingAccountManagementResponse;
import com.bakaroo.bingo.backend.feature.wallet.dto.ReceivingAccountUpdateRequest;
import com.bakaroo.bingo.backend.feature.wallet.dto.TelebirrDepositAccountRequest;
import com.bakaroo.bingo.backend.feature.wallet.dto.TelebirrDepositAccountResponse;
import com.bakaroo.bingo.backend.feature.wallet.service.DepositBankAccountService;
import com.bakaroo.bingo.backend.feature.auth.service.BingoUserPrincipal;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
public class DepositBankAccountController {
    private final DepositBankAccountService service;

    public DepositBankAccountController(DepositBankAccountService service) { this.service = service; }

    @GetMapping("/admin/deposit-bank-accounts")
    @PreAuthorize("hasAuthority('GATEWAY_RECEIVING_ACCOUNT_VIEW')")
    public List<DepositBankAccountResponse> all() { return service.allAccounts(); }

    @PostMapping("/admin/deposit-bank-accounts")
    @PreAuthorize("hasAuthority('GATEWAY_RECEIVING_ACCOUNT_MANAGE') and hasAuthority('GATEWAY_RECEIVING_ACCOUNT_ACTIVATE')")
    public DepositBankAccountResponse create(@AuthenticationPrincipal BingoUserPrincipal principal,
            @Valid @RequestBody DepositBankAccountRequest request) {
        return service.create(principal, request);
    }

    @GetMapping("/admin/deposit-bank-accounts/telebirr")
    @PreAuthorize("hasAuthority('GATEWAY_RECEIVING_ACCOUNT_VIEW')")
    public List<TelebirrDepositAccountResponse> telebirrRecipients() {
        return service.telebirrRecipients();
    }

    @PostMapping("/admin/deposit-bank-accounts/telebirr")
    @PreAuthorize("hasAuthority('GATEWAY_RECEIVING_ACCOUNT_MANAGE') and hasAuthority('GATEWAY_RECEIVING_ACCOUNT_ACTIVATE')")
    public TelebirrDepositAccountResponse createTelebirrRecipient(
            @AuthenticationPrincipal BingoUserPrincipal principal,
            @Valid @RequestBody TelebirrDepositAccountRequest request) {
        return service.createTelebirrRecipient(principal, request);
    }

    @PutMapping("/admin/deposit-bank-accounts/telebirr/{accountId}/enabled")
    @PreAuthorize("hasAuthority('GATEWAY_RECEIVING_ACCOUNT_ACTIVATE')")
    public TelebirrDepositAccountResponse setTelebirrRecipientEnabled(
            @AuthenticationPrincipal BingoUserPrincipal principal,
            @PathVariable Long accountId,
            @RequestParam boolean enabled) {
        return service.setTelebirrRecipientEnabled(principal, accountId, enabled);
    }

    @PutMapping("/admin/deposit-bank-accounts/{accountId}/active")
    @PreAuthorize("hasAuthority('GATEWAY_RECEIVING_ACCOUNT_ACTIVATE')")
    public DepositBankAccountResponse setActive(@AuthenticationPrincipal BingoUserPrincipal principal,
            @PathVariable Long accountId, @RequestParam boolean active) {
        return service.updateActiveStatus(principal, accountId, active);
    }

    @PutMapping("/admin/deposit-bank-accounts/{accountId}/player-deposit-eligibility")
    @PreAuthorize("hasAuthority('GATEWAY_RECEIVING_ACCOUNT_MANAGE')")
    public DepositBankAccountResponse setPlayerDepositEligibility(
            @AuthenticationPrincipal BingoUserPrincipal principal, @PathVariable Long accountId,
            @RequestParam boolean enabled) {
        return service.updatePlayerDepositEligibility(principal, accountId, enabled);
    }

    @GetMapping("/admin/payment-gateway/receiving-accounts")
    @PreAuthorize("hasAuthority('GATEWAY_RECEIVING_ACCOUNT_VIEW')")
    public List<ReceivingAccountManagementResponse> managedAccounts() {
        return service.managedAccounts();
    }

    @PostMapping("/admin/payment-gateway/receiving-accounts")
    @PreAuthorize("hasAuthority('GATEWAY_RECEIVING_ACCOUNT_MANAGE')")
    public ReceivingAccountManagementResponse createManagedAccount(
            @AuthenticationPrincipal BingoUserPrincipal principal,
            @Valid @RequestBody ReceivingAccountCreateRequest request) {
        return service.createManaged(principal, request);
    }

    @GetMapping("/admin/payment-gateway/receiving-accounts/{accountId}")
    @PreAuthorize("hasAuthority('GATEWAY_RECEIVING_ACCOUNT_VIEW')")
    public ReceivingAccountManagementResponse managedAccount(@PathVariable Long accountId) {
        return service.managedAccount(accountId);
    }

    @PutMapping("/admin/payment-gateway/receiving-accounts/{accountId}")
    @PreAuthorize("hasAuthority('GATEWAY_RECEIVING_ACCOUNT_MANAGE')")
    public ReceivingAccountManagementResponse updateManagedAccount(
            @AuthenticationPrincipal BingoUserPrincipal principal,
            @PathVariable Long accountId,
            @Valid @RequestBody ReceivingAccountUpdateRequest request) {
        return service.updateManaged(principal, accountId, request);
    }
}
