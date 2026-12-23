package com.bakaroo.bingo.backend.feature.wallet.controller;

import com.bakaroo.bingo.backend.common.api.PageResponse;
import com.bakaroo.bingo.backend.common.validation.ReportRangeValidator;
import com.bakaroo.bingo.backend.common.idempotency.IdempotentResult;
import com.bakaroo.bingo.backend.feature.auth.service.BingoUserPrincipal;
import com.bakaroo.bingo.backend.feature.wallet.dto.DepositApprovalRequest;
import com.bakaroo.bingo.backend.feature.wallet.dto.DepositAutomationControlRequest;
import com.bakaroo.bingo.backend.feature.wallet.dto.DepositAutomationControlResponse;
import com.bakaroo.bingo.backend.feature.wallet.dto.DepositClaimResponse;
import com.bakaroo.bingo.backend.feature.wallet.dto.DepositPaymentEvidenceResponse;
import com.bakaroo.bingo.backend.feature.wallet.dto.DepositRejectionRequest;
import com.bakaroo.bingo.backend.feature.wallet.dto.DepositPostingResponse;
import com.bakaroo.bingo.backend.feature.wallet.dto.DepositVerificationDiscrepancyResponse;
import com.bakaroo.bingo.backend.feature.wallet.dto.DepositReportResponse;
import com.bakaroo.bingo.backend.feature.wallet.dto.DepositVerificationRequest;
import com.bakaroo.bingo.backend.feature.wallet.dto.DepositVerificationResponse;
import com.bakaroo.bingo.backend.feature.wallet.dto.DepositStatementEntryResponse;
import com.bakaroo.bingo.backend.feature.wallet.dto.DepositReceivingAccountRemediationRequest;
import com.bakaroo.bingo.backend.feature.wallet.dto.DepositStatementReconciliationRequest;
import com.bakaroo.bingo.backend.feature.wallet.dto.DepositStatementEntryResponse;
import com.bakaroo.bingo.backend.feature.wallet.entity.DepositClaimStatus;
import com.bakaroo.bingo.backend.feature.wallet.service.DepositFinancialService;
import com.bakaroo.bingo.backend.feature.wallet.service.DepositAutomationControlService;
import com.bakaroo.bingo.backend.feature.wallet.service.WalletService;
import jakarta.validation.Valid;
import java.time.Instant;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.format.annotation.DateTimeFormat;
import java.util.List;

@RestController
@RequestMapping("/api/v1/admin/deposits")
@PreAuthorize("hasAnyRole('ADMIN','SUPPORT')")
public class AdminDepositController {

    private final WalletService walletService;
    private final DepositFinancialService depositFinancialService;
    private final DepositAutomationControlService automationControlService;

    public AdminDepositController(WalletService walletService, DepositFinancialService depositFinancialService,
            DepositAutomationControlService automationControlService) {
        this.walletService = walletService;
        this.depositFinancialService = depositFinancialService;
        this.automationControlService = automationControlService;
    }

    @GetMapping("/automation-control")
    @PreAuthorize("hasRole('ADMIN')")
    public DepositAutomationControlResponse automationControl() {
        return automationControlService.current();
    }

    @PostMapping("/automation-control")
    @PreAuthorize("hasRole('ADMIN')")
    public DepositAutomationControlResponse updateAutomationControl(
            @AuthenticationPrincipal BingoUserPrincipal principal,
            @Valid @RequestBody DepositAutomationControlRequest request) {
        return automationControlService.update(principal.getUser(), request);
    }

    @GetMapping
    public PageResponse<DepositClaimResponse> list(@AuthenticationPrincipal BingoUserPrincipal principal,
            @RequestParam(required = false) DepositClaimStatus status,
            @RequestParam(required = false) String query,
            @PageableDefault(size = 20) Pageable pageable) {
        return PageResponse.from(walletService.getAdminDeposits(status, query, pageable, principal));
    }

    @GetMapping("/{id}")
    public DepositClaimResponse get(@PathVariable Long id, @AuthenticationPrincipal BingoUserPrincipal principal) {
        return walletService.getAdminDeposit(id, principal);
    }

    @GetMapping("/{id}/payment-evidence")
    public List<DepositPaymentEvidenceResponse> paymentEvidence(@PathVariable Long id,
            @AuthenticationPrincipal BingoUserPrincipal principal) {
        return depositFinancialService.paymentEvidence(id, principal);
    }

    @GetMapping("/report")
    public PageResponse<DepositReportResponse> depositReport(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to,
            @RequestParam(required = false) String query,
            @RequestParam(required = false) DepositClaimStatus status,
            @PageableDefault(size = 100) Pageable pageable) {
        ReportRangeValidator.validate(from, to);
        return PageResponse.from(walletService.depositReport(from, to, query, status, pageable));
    }

    @PostMapping("/{id}/approve")
    public ResponseEntity<DepositClaimResponse> approve(@PathVariable Long id,
            @AuthenticationPrincipal BingoUserPrincipal principal,
            @Valid @RequestBody DepositApprovalRequest request,
            @RequestHeader("Idempotency-Key") String idempotencyKey) {
        IdempotentResult<DepositClaimResponse> result = depositFinancialService.approve(id, principal, request,
                idempotencyKey);
        return ResponseEntity.status(result.statusCode()).body(result.body());
    }

    @PostMapping("/{id}/confirm")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<DepositClaimResponse> confirmApproval(@PathVariable Long id,
            @AuthenticationPrincipal BingoUserPrincipal principal,
            @RequestHeader("Idempotency-Key") String idempotencyKey) {
        IdempotentResult<DepositClaimResponse> result = depositFinancialService.confirmApproval(id, principal,
                idempotencyKey);
        return ResponseEntity.status(result.statusCode()).body(result.body());
    }

    @PostMapping("/{id}/reject")
    public ResponseEntity<DepositClaimResponse> reject(@PathVariable Long id,
            @AuthenticationPrincipal BingoUserPrincipal principal,
            @Valid @RequestBody DepositRejectionRequest request,
            @RequestHeader("Idempotency-Key") String idempotencyKey) {
        IdempotentResult<DepositClaimResponse> result = depositFinancialService.reject(id, principal, request,
                idempotencyKey);
        return ResponseEntity.status(result.statusCode()).body(result.body());
    }

    @PostMapping("/{id}/verify")
    @PreAuthorize("hasAnyRole('ADMIN','SUPPORT')")
    public ResponseEntity<DepositVerificationResponse> verify(@PathVariable Long id,
            @AuthenticationPrincipal BingoUserPrincipal principal,
            @Valid @RequestBody DepositVerificationRequest request,
            @RequestHeader("Idempotency-Key") String idempotencyKey) {
        IdempotentResult<DepositVerificationResponse> result = depositFinancialService.verify(id, principal, request,
                idempotencyKey);
        return ResponseEntity.status(result.statusCode()).body(result.body());
    }

    @PostMapping("/statement-entries")
    public ResponseEntity<DepositStatementEntryResponse> reconcileStatementEntry(
            @AuthenticationPrincipal BingoUserPrincipal principal,
            @Valid @RequestBody DepositStatementReconciliationRequest request,
            @RequestHeader("Idempotency-Key") String idempotencyKey) {
        IdempotentResult<DepositStatementEntryResponse> result = depositFinancialService
                .reconcileStatementEntry(principal, request, idempotencyKey);
        return ResponseEntity.status(result.statusCode()).body(result.body());
    }

    @GetMapping("/{id}/statement-entries")
    public PageResponse<DepositStatementEntryResponse> statementEntries(@PathVariable Long id,
            @AuthenticationPrincipal BingoUserPrincipal principal,
            @RequestParam(required = false) String query,
            @PageableDefault(size = 20) Pageable pageable) {
        return PageResponse.from(depositFinancialService.searchStatementEntries(id, principal, query, pageable));
    }

    @PostMapping("/{id}/receiving-account-remediation")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<DepositClaimResponse> remediateReceivingAccount(@PathVariable Long id,
            @AuthenticationPrincipal BingoUserPrincipal principal,
            @Valid @RequestBody DepositReceivingAccountRemediationRequest request,
            @RequestHeader("Idempotency-Key") String idempotencyKey) {
        IdempotentResult<DepositClaimResponse> result = depositFinancialService.remediateReceivingAccount(
                id, principal, request, idempotencyKey);
        return ResponseEntity.status(result.statusCode()).body(result.body());
    }

    @GetMapping("/{id}/verifications")
    public List<DepositVerificationResponse> verificationHistory(@PathVariable Long id,
            @AuthenticationPrincipal BingoUserPrincipal principal) {
        return depositFinancialService.verificationHistory(id, principal);
    }

    @GetMapping("/{id}/posting")
    @PreAuthorize("hasAnyRole('ADMIN','SUPPORT')")
    public DepositPostingResponse posting(@PathVariable Long id) {
        return depositFinancialService.getPosting(id);
    }

    @GetMapping("/verification-discrepancies")
    @PreAuthorize("hasRole('ADMIN')")
    public List<DepositVerificationDiscrepancyResponse> verificationDiscrepancies() {
        return depositFinancialService.verificationDiscrepancies();
    }
}
