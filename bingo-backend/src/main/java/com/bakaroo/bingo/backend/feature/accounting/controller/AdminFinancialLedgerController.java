package com.bakaroo.bingo.backend.feature.accounting.controller;

import com.bakaroo.bingo.backend.common.api.PageResponse;
import com.bakaroo.bingo.backend.feature.accounting.dto.FinancialLedgerJournalDetailResponse;
import com.bakaroo.bingo.backend.feature.accounting.dto.FinancialLedgerJournalSummary;
import com.bakaroo.bingo.backend.feature.accounting.dto.FinancialLedgerTrialBalanceResponse;
import com.bakaroo.bingo.backend.feature.accounting.dto.WalletLedgerReconciliationItem;
import com.bakaroo.bingo.backend.feature.accounting.dto.FinancialLedgerIntegrityItem;
import com.bakaroo.bingo.backend.feature.accounting.dto.FinancialLedgerBackfillReport;
import com.bakaroo.bingo.backend.feature.accounting.dto.FinancialLedgerBackfillApplyRequest;
import com.bakaroo.bingo.backend.feature.accounting.dto.FinancialLedgerBackfillApprovalRequest;
import com.bakaroo.bingo.backend.feature.accounting.dto.FinancialLedgerBackfillPlanResponse;
import com.bakaroo.bingo.backend.feature.accounting.service.FinancialLedgerBackfillService;
import com.bakaroo.bingo.backend.feature.accounting.service.FinancialLedgerQueryService;
import com.bakaroo.bingo.backend.feature.auth.service.BingoUserPrincipal;
import com.bakaroo.bingo.backend.feature.audit.service.AuditLogService;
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
import java.util.LinkedHashMap;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/admin/finance/ledger")
@PreAuthorize("denyAll()")
public class AdminFinancialLedgerController {
    private final FinancialLedgerQueryService queryService;
    private final FinancialLedgerBackfillService backfillService;
    private final AuditLogService audit;

    public AdminFinancialLedgerController(FinancialLedgerQueryService queryService,
            FinancialLedgerBackfillService backfillService, AuditLogService audit) {
        this.queryService = queryService;
        this.backfillService = backfillService;
        this.audit = audit;
    }

    @GetMapping("/journals")
    @PreAuthorize("hasAuthority('FINANCE_LEDGER_VIEW')")
    public PageResponse<FinancialLedgerJournalSummary> journals(
            @RequestParam(required = false) String query,
            @RequestParam(required = false) String currency,
            @RequestParam(required = false) String accountCode,
            @AuthenticationPrincipal BingoUserPrincipal principal,
            @PageableDefault(size = 25) Pageable pageable) {
        var result = queryService.searchJournals(query, currency, accountCode, pageable);
        recordReportExecution(principal, "financial-ledger-journal", Map.of(
                "currency", nullToMarker(currency), "accountCode", nullToMarker(accountCode),
                "page", result.getNumber(), "pageSize", result.getSize(), "totalRows", result.getTotalElements()));
        return PageResponse.from(result);
    }

    @GetMapping("/journals/{journalId}")
    @PreAuthorize("hasAuthority('FINANCE_LEDGER_VIEW')")
    public FinancialLedgerJournalDetailResponse journal(@PathVariable Long journalId,
            @AuthenticationPrincipal BingoUserPrincipal principal) {
        var result = queryService.journalDetail(journalId);
        recordReportExecution(principal, "financial-ledger-journal-detail", Map.of("journalId", journalId));
        return result;
    }

    @GetMapping("/trial-balance")
    @PreAuthorize("hasAuthority('FINANCE_LEDGER_VIEW')")
    public FinancialLedgerTrialBalanceResponse trialBalance(@RequestParam String currency,
            @RequestParam(defaultValue = "false") boolean syntheticOnly,
            @RequestParam(required = false) String asOf,
            @RequestParam(defaultValue = "UTC") String timezone,
            @AuthenticationPrincipal BingoUserPrincipal principal) {
        var result = queryService.trialBalance(currency, syntheticOnly, asOf, timezone);
        recordReportExecution(principal, "financial-ledger-trial-balance", Map.of(
                "currency", currency, "syntheticOnly", syntheticOnly,
                "asOf", nullToMarker(asOf), "timezone", timezone,
                "accountCount", result.accounts().size()));
        return result;
    }

    @GetMapping("/wallet-reconciliation")
    @PreAuthorize("hasAuthority('FINANCE_LEDGER_VIEW')")
    public PageResponse<WalletLedgerReconciliationItem> walletReconciliation(
            @RequestParam(required = false) String currency,
            @AuthenticationPrincipal BingoUserPrincipal principal,
            @PageableDefault(size = 25) Pageable pageable) {
        var result = queryService.reconcileWallets(currency, pageable);
        recordReportExecution(principal, "wallet-ledger-reconciliation", Map.of(
                "currency", nullToMarker(currency), "page", result.getNumber(),
                "pageSize", result.getSize(), "totalRows", result.getTotalElements()));
        return PageResponse.from(result);
    }

    @GetMapping("/integrity/unbalanced-journals")
    @PreAuthorize("hasAuthority('FINANCE_LEDGER_VIEW')")
    public PageResponse<FinancialLedgerIntegrityItem> unbalancedJournals(
            @RequestParam(required = false) String currency,
            @RequestParam(defaultValue = "false") boolean syntheticOnly,
            @AuthenticationPrincipal BingoUserPrincipal principal,
            @PageableDefault(size = 25) Pageable pageable) {
        var result = queryService.unbalancedJournals(currency, syntheticOnly, pageable);
        recordReportExecution(principal, "financial-journal-integrity", Map.of(
                "currency", nullToMarker(currency), "syntheticOnly", syntheticOnly, "page", result.getNumber(),
                "pageSize", result.getSize(), "totalRows", result.getTotalElements()));
        return PageResponse.from(result);
    }

    @GetMapping("/backfill/report")
    @PreAuthorize("hasAuthority('FINANCE_LEDGER_BACKFILL_PREVIEW')")
    public FinancialLedgerBackfillReport backfillReport(@AuthenticationPrincipal BingoUserPrincipal principal) {
        var result = backfillService.dryRun();
        recordReportExecution(principal, "financial-ledger-backfill-preview", Map.of(
                "walletTransactionsScanned", result.walletTransactionsScanned(),
                "journalCandidatesAssessed", result.journalCandidatesAssessed(),
                "exceptionCount", result.exceptions().size(),
                "journalConflicts", result.journalConflicts()));
        return result;
    }

    @PostMapping("/backfill/plans")
    @PreAuthorize("hasAuthority('FINANCE_LEDGER_BACKFILL_PREPARE')")
    public FinancialLedgerBackfillPlanResponse createBackfillPlan(
            @AuthenticationPrincipal BingoUserPrincipal principal) {
        return backfillService.createPlan(principal.getUser());
    }

    @PostMapping("/backfill/plans/{planId}/approve")
    @PreAuthorize("hasAuthority('FINANCE_LEDGER_BACKFILL_APPROVE')")
    public FinancialLedgerBackfillPlanResponse approveBackfillPlan(@PathVariable String planId,
            @AuthenticationPrincipal BingoUserPrincipal principal,
            @Valid @RequestBody FinancialLedgerBackfillApprovalRequest request) {
        return backfillService.approvePlan(planId, principal.getUser(), request.reconciliationEvidenceReference());
    }

    @PostMapping("/backfill/apply")
    @PreAuthorize("hasAuthority('FINANCE_LEDGER_BACKFILL_EXECUTE')")
    public FinancialLedgerBackfillPlanResponse applyBackfill(
            @AuthenticationPrincipal BingoUserPrincipal principal,
            @Valid @RequestBody FinancialLedgerBackfillApplyRequest request) {
        return backfillService.applyApprovedPlan(request.planId(), principal.getUser());
    }

    private void recordReportExecution(BingoUserPrincipal principal, String reportId, Map<String, Object> filters) {
        Map<String, Object> metadata = new LinkedHashMap<>(filters);
        metadata.put("reportId", reportId);
        metadata.put("outcome", "SUCCESS");
        audit.record(principal.getUser(), "FINANCIAL_REPORT_EXECUTED", "FINANCIAL_REPORT", null,
                null, null, metadata);
    }

    private static String nullToMarker(String value) {
        return value == null ? "ALL" : value;
    }
}
