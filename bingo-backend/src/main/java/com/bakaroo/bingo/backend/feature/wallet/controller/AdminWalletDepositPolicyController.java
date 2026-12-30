package com.bakaroo.bingo.backend.feature.wallet.controller;

import com.bakaroo.bingo.backend.common.api.PageResponse;
import com.bakaroo.bingo.backend.common.idempotency.IdempotentResult;
import com.bakaroo.bingo.backend.feature.auth.service.BingoUserPrincipal;
import com.bakaroo.bingo.backend.feature.wallet.dto.WalletDepositPolicyRequest;
import com.bakaroo.bingo.backend.feature.wallet.dto.WalletDepositPolicyResponse;
import com.bakaroo.bingo.backend.feature.wallet.service.WalletDepositPolicyService;
import jakarta.validation.Valid;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin/wallet/deposit-policy")
@PreAuthorize("denyAll()")
public class AdminWalletDepositPolicyController {
    private final WalletDepositPolicyService service;

    public AdminWalletDepositPolicyController(WalletDepositPolicyService service) {
        this.service = service;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('FINANCE_DEPOSIT_POLICY_MANAGE')")
    public WalletDepositPolicyResponse currentPolicy() {
        return service.currentPolicy();
    }

    @GetMapping("/history")
    @PreAuthorize("hasAuthority('FINANCE_DEPOSIT_POLICY_MANAGE')")
    public PageResponse<WalletDepositPolicyResponse> policyHistory(@PageableDefault(size = 20) Pageable pageable) {
        return PageResponse.from(service.policyHistory(pageable));
    }

    @PostMapping
    @PreAuthorize("hasAuthority('FINANCE_DEPOSIT_POLICY_MANAGE')")
    public ResponseEntity<WalletDepositPolicyResponse> savePolicy(
            @AuthenticationPrincipal BingoUserPrincipal principal,
            @Valid @RequestBody WalletDepositPolicyRequest request,
            @RequestHeader("Idempotency-Key") String idempotencyKey) {
        IdempotentResult<WalletDepositPolicyResponse> result = service.savePolicy(principal, request, idempotencyKey);
        return ResponseEntity.status(result.statusCode()).body(result.body());
    }
}
