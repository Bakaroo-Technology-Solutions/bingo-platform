package com.bakaroo.bingo.backend.feature.wallet.controller;

import com.bakaroo.bingo.backend.common.idempotency.IdempotentResult;
import com.bakaroo.bingo.backend.feature.auth.service.BingoUserPrincipal;
import com.bakaroo.bingo.backend.feature.wallet.dto.WalletAdjustmentRequest;
import com.bakaroo.bingo.backend.feature.wallet.dto.WalletAdjustmentResponse;
import com.bakaroo.bingo.backend.feature.wallet.dto.WalletAdjustmentRequestResponse;
import com.bakaroo.bingo.backend.feature.wallet.dto.WalletAdjustmentReviewRequest;
import com.bakaroo.bingo.backend.feature.wallet.dto.WalletAdjustmentSubmissionRequest;
import com.bakaroo.bingo.backend.feature.wallet.service.WalletAdjustmentService;
import com.bakaroo.bingo.backend.feature.wallet.service.WalletService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import com.bakaroo.bingo.backend.common.idempotency.IdempotentResult;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import java.util.List;

@RestController
@RequestMapping("/api/v1/admin")
@PreAuthorize("denyAll()")
public class AdminWalletAdjustmentController {

    private final WalletService walletService;
    private final WalletAdjustmentService adjustmentService;

    public AdminWalletAdjustmentController(WalletService walletService, WalletAdjustmentService adjustmentService) {
        this.walletService = walletService;
        this.adjustmentService = adjustmentService;
    }

    @PostMapping("/players/{id}/wallet-adjustments")
    @PreAuthorize("hasAuthority('FINANCE_WALLET_ADJUSTMENT_REQUEST')")
    public ResponseEntity<WalletAdjustmentResponse> adjust(@PathVariable Long id,
            @AuthenticationPrincipal BingoUserPrincipal principal,
            @Valid @RequestBody WalletAdjustmentRequest request,
            @RequestHeader("Idempotency-Key") String idempotencyKey) {
        IdempotentResult<WalletAdjustmentResponse> result = walletService.adjustPlayerWallet(id, principal, request,
                idempotencyKey);
        return ResponseEntity.status(result.statusCode()).body(result.body());
    }

    @PostMapping("/players/{id}/wallet-adjustments/requests")
    @PreAuthorize("hasAuthority('FINANCE_WALLET_ADJUSTMENT_REQUEST')")
    public ResponseEntity<WalletAdjustmentRequestResponse> submit(@PathVariable Long id,
            @AuthenticationPrincipal BingoUserPrincipal principal,
            @Valid @RequestBody WalletAdjustmentSubmissionRequest request,
            @RequestHeader("Idempotency-Key") String idempotencyKey) {
        IdempotentResult<WalletAdjustmentRequestResponse> result = adjustmentService.submit(id, principal, request,
                idempotencyKey);
        return ResponseEntity.status(result.statusCode()).body(result.body());
    }

    @GetMapping("/players/{id}/wallet-adjustments/requests")
    @PreAuthorize("hasAuthority('FINANCE_WALLET_ADJUSTMENT_VIEW')")
    public List<WalletAdjustmentRequestResponse> history(@PathVariable Long id) {
        return adjustmentService.history(id);
    }

    @GetMapping("/wallet-adjustment-requests")
    @PreAuthorize("hasAuthority('FINANCE_WALLET_ADJUSTMENT_VIEW')")
    public List<WalletAdjustmentRequestResponse> pending() {
        return adjustmentService.pending();
    }

    @PostMapping("/wallet-adjustment-requests/{requestId}/approve")
    @PreAuthorize("hasAuthority('FINANCE_WALLET_ADJUSTMENT_APPROVE')")
    public ResponseEntity<WalletAdjustmentRequestResponse> approve(@PathVariable Long requestId,
            @AuthenticationPrincipal BingoUserPrincipal principal,
            @Valid @RequestBody WalletAdjustmentReviewRequest request,
            @RequestHeader("Idempotency-Key") String idempotencyKey) {
        IdempotentResult<WalletAdjustmentRequestResponse> result = adjustmentService.approve(requestId, principal,
                request, idempotencyKey);
        return ResponseEntity.status(result.statusCode()).body(result.body());
    }

    @PostMapping("/wallet-adjustment-requests/{requestId}/reject")
    @PreAuthorize("hasAuthority('FINANCE_WALLET_ADJUSTMENT_REJECT')")
    public ResponseEntity<WalletAdjustmentRequestResponse> reject(@PathVariable Long requestId,
            @AuthenticationPrincipal BingoUserPrincipal principal,
            @Valid @RequestBody WalletAdjustmentReviewRequest request,
            @RequestHeader("Idempotency-Key") String idempotencyKey) {
        IdempotentResult<WalletAdjustmentRequestResponse> result = adjustmentService.reject(requestId, principal,
                request, idempotencyKey);
        return ResponseEntity.status(result.statusCode()).body(result.body());
    }
}
