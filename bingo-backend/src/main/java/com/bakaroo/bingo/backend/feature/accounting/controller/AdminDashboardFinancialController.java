package com.bakaroo.bingo.backend.feature.accounting.controller;

import com.bakaroo.bingo.backend.feature.accounting.dto.DashboardFinancialOverviewResponse;
import com.bakaroo.bingo.backend.feature.accounting.dto.DashboardFinancialTrendsResponse;
import com.bakaroo.bingo.backend.feature.accounting.service.FinancialLedgerQueryService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin/dashboard")
@PreAuthorize("denyAll()")
public class AdminDashboardFinancialController {
    private final FinancialLedgerQueryService ledger;

    public AdminDashboardFinancialController(FinancialLedgerQueryService ledger) {
        this.ledger = ledger;
    }

    @GetMapping("/finance")
    @PreAuthorize("hasAuthority('FINANCE_LEDGER_VIEW')")
    public DashboardFinancialOverviewResponse overview() {
        return ledger.dashboardOverview();
    }

    @GetMapping("/finance/trends")
    @PreAuthorize("hasAuthority('FINANCE_LEDGER_VIEW')")
    public DashboardFinancialTrendsResponse trends(@RequestParam(defaultValue = "7") int days) {
        return ledger.dashboardTrends(days);
    }
}
