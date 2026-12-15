package com.bakaroo.bingo.backend.feature.accounting.controller;

import com.bakaroo.bingo.backend.common.api.PageResponse;
import com.bakaroo.bingo.backend.feature.accounting.dto.FinancialLedgerJournalDetailResponse;
import com.bakaroo.bingo.backend.feature.accounting.dto.FinancialLedgerJournalSummary;
import com.bakaroo.bingo.backend.feature.accounting.dto.FinancialLedgerTrialBalanceResponse;
import com.bakaroo.bingo.backend.feature.accounting.dto.WalletLedgerReconciliationItem;
import com.bakaroo.bingo.backend.feature.accounting.dto.FinancialLedgerBackfillReport;
import com.bakaroo.bingo.backend.feature.accounting.dto.FinancialLedgerBackfillApplyRequest;
import com.bakaroo.bingo.backend.feature.accounting.dto.FinancialLedgerBackfillApprovalRequest;
import com.bakaroo.bingo.backend.feature.accounting.dto.FinancialLedgerBackfillPlanResponse;
import com.bakaroo.bingo.backend.feature.accounting.service.FinancialLedgerBackfillService;
import com.bakaroo.bingo.backend.feature.accounting.service.FinancialLedgerQueryService;
import com.bakaroo.bingo.backend.feature.auth.service.BingoUserPrincipal;
import jakarta.validation.Valid;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.security.core.annotation.AuthenticationPrincipal;

@RestController
@RequestMapping("/api/v1/admin/finance/ledger")
@PreAuthorize("hasRole('ADMIN')")
public class AdminFinancialLedgerController {
    private final FinancialLedgerQueryService queryService;
    private final FinancialLedgerBackfillService backfillService;

    public AdminFinancialLedgerController(FinancialLedgerQueryService queryService,
            FinancialLedgerBackfillService backfillService) {
        this.queryService = queryService;
        this.backfillService = backfillService;
    }

    @GetMapping("/journals")
    public PageResponse<FinancialLedgerJournalSummary> journals(
            @RequestParam(required = false) String query,
            @RequestParam(required = false) String currency,
            @RequestParam(required = false) String accountCode,
            @PageableDefault(size = 25) Pageable pageable) {
        return PageResponse.from(queryService.searchJournals(query, currency, accountCode, pageable));
    }

    @GetMapping("/journals/{journalId}")
    public FinancialLedgerJournalDetailResponse journal(@PathVariable Long journalId) {
        return queryService.journalDetail(journalId);
    }

    @GetMapping("/trial-balance")
    public FinancialLedgerTrialBalanceResponse trialBalance(@RequestParam String currency,
            @RequestParam(defaultValue = "false") boolean syntheticOnly,
            @RequestParam(required = false) String asOf,
            @RequestParam(defaultValue = "UTC") String timezone) {
        return queryService.trialBalance(currency, syntheticOnly, asOf, timezone);
    }

    @GetMapping("/wallet-reconciliation")
    public PageResponse<WalletLedgerReconciliationItem> walletReconciliation(
            @RequestParam(required = false) String currency,
            @PageableDefault(size = 25) Pageable pageable) {
        return PageResponse.from(queryService.reconcileWallets(currency, pageable));
    }

    @GetMapping("/backfill/report")
    public FinancialLedgerBackfillReport backfillReport() {
        return backfillService.dryRun();
    }

    @PostMapping("/backfill/plans")
    public FinancialLedgerBackfillPlanResponse createBackfillPlan(
            @AuthenticationPrincipal BingoUserPrincipal principal) {
        return backfillService.createPlan(principal.getUser());
    }

    @PostMapping("/backfill/plans/{planId}/approve")
    @PreAuthorize("hasRole('ADMIN') and hasAuthority('FINANCE_LEDGER_BACKFILL_APPLY')")
    public FinancialLedgerBackfillPlanResponse approveBackfillPlan(@PathVariable String planId,
            @AuthenticationPrincipal BingoUserPrincipal principal,
            @Valid @RequestBody FinancialLedgerBackfillApprovalRequest request) {
        return backfillService.approvePlan(planId, principal.getUser(), request.reconciliationEvidenceReference());
    }

    @PostMapping("/backfill/apply")
    @PreAuthorize("hasRole('ADMIN') and hasAuthority('FINANCE_LEDGER_BACKFILL_APPLY')")
    public FinancialLedgerBackfillPlanResponse applyBackfill(
            @AuthenticationPrincipal BingoUserPrincipal principal,
            @Valid @RequestBody FinancialLedgerBackfillApplyRequest request) {
        return backfillService.applyApprovedPlan(request.planId(), principal.getUser());
    }
}
