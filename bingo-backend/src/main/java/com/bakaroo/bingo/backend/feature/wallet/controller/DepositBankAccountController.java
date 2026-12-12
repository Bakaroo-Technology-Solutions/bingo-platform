package com.bakaroo.bingo.backend.feature.wallet.controller;

import com.bakaroo.bingo.backend.feature.wallet.dto.DepositBankAccountRequest;
import com.bakaroo.bingo.backend.feature.wallet.dto.DepositBankAccountResponse;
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
    @PreAuthorize("hasAnyRole('ADMIN','SUPPORT')")
    public List<DepositBankAccountResponse> all() { return service.allAccounts(); }

    @PostMapping("/admin/deposit-bank-accounts")
    @PreAuthorize("hasAnyRole('ADMIN','SUPPORT')")
    public DepositBankAccountResponse create(@AuthenticationPrincipal BingoUserPrincipal principal,
            @Valid @RequestBody DepositBankAccountRequest request) {
        return service.create(principal, request);
    }

    @GetMapping("/admin/deposit-bank-accounts/telebirr")
    @PreAuthorize("hasRole('ADMIN')")
    public List<TelebirrDepositAccountResponse> telebirrRecipients() {
        return service.telebirrRecipients();
    }

    @PostMapping("/admin/deposit-bank-accounts/telebirr")
    @PreAuthorize("hasRole('ADMIN')")
    public TelebirrDepositAccountResponse createTelebirrRecipient(
            @AuthenticationPrincipal BingoUserPrincipal principal,
            @Valid @RequestBody TelebirrDepositAccountRequest request) {
        return service.createTelebirrRecipient(principal, request);
    }

    @PutMapping("/admin/deposit-bank-accounts/telebirr/{accountId}/enabled")
    @PreAuthorize("hasRole('ADMIN')")
    public TelebirrDepositAccountResponse setTelebirrRecipientEnabled(
            @AuthenticationPrincipal BingoUserPrincipal principal,
            @PathVariable Long accountId,
            @RequestParam boolean enabled) {
        return service.setTelebirrRecipientEnabled(principal, accountId, enabled);
    }

    @PutMapping("/admin/deposit-bank-accounts/{accountId}/active")
    @PreAuthorize("hasAnyRole('ADMIN','SUPPORT')")
    public DepositBankAccountResponse setActive(@AuthenticationPrincipal BingoUserPrincipal principal,
            @PathVariable Long accountId, @RequestParam boolean active) {
        return service.updateActiveStatus(principal, accountId, active);
    }

    @PutMapping("/admin/deposit-bank-accounts/{accountId}/player-deposit-eligibility")
    @PreAuthorize("hasAnyRole('ADMIN','SUPPORT')")
    public DepositBankAccountResponse setPlayerDepositEligibility(
            @AuthenticationPrincipal BingoUserPrincipal principal, @PathVariable Long accountId,
            @RequestParam boolean enabled) {
        return service.updatePlayerDepositEligibility(principal, accountId, enabled);
    }
}
