package com.bakaroo.bingo.backend.feature.accounting.controller;

import com.bakaroo.bingo.backend.common.api.PageResponse;
import com.bakaroo.bingo.backend.feature.accounting.dto.FinancialLedgerJournalDetailResponse;
import com.bakaroo.bingo.backend.feature.accounting.dto.FinancialLedgerJournalSummary;
import com.bakaroo.bingo.backend.feature.accounting.dto.FinancialLedgerTrialBalanceItem;
import com.bakaroo.bingo.backend.feature.accounting.dto.WalletLedgerReconciliationItem;
import com.bakaroo.bingo.backend.feature.accounting.dto.FinancialLedgerBackfillReport;
import com.bakaroo.bingo.backend.feature.accounting.service.FinancialLedgerBackfillService;
import com.bakaroo.bingo.backend.feature.accounting.service.FinancialLedgerQueryService;
import java.util.List;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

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
    public List<FinancialLedgerTrialBalanceItem> trialBalance(@RequestParam String currency) {
        return queryService.trialBalance(currency);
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

    @PostMapping("/backfill/apply")
    public FinancialLedgerBackfillReport applyBackfill() {
        return backfillService.apply();
    }
}
