package com.bakaroo.bingo.backend.feature.accounting.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.bakaroo.bingo.backend.feature.accounting.service.FinancialLedgerBackfillService;
import com.bakaroo.bingo.backend.feature.accounting.service.FinancialLedgerQueryService;
import com.bakaroo.bingo.backend.feature.audit.service.AuditLogService;
import com.bakaroo.bingo.backend.feature.auth.service.BingoUserPrincipal;
import com.bakaroo.bingo.backend.feature.user.entity.User;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;

class AdminFinancialLedgerControllerAuditTest {
    @Test
    void recordsFinancialReportExecutionWithScopeAndCompleteResultCount() {
        FinancialLedgerQueryService query = mock(FinancialLedgerQueryService.class);
        AuditLogService audit = mock(AuditLogService.class);
        BingoUserPrincipal principal = mock(BingoUserPrincipal.class);
        User actor = mock(User.class);
        when(principal.getUser()).thenReturn(actor);
        when(query.unbalancedJournals("ETB", false, PageRequest.of(0, 25)))
                .thenReturn(new PageImpl<>(java.util.List.of(), PageRequest.of(0, 25), 0));
        AdminFinancialLedgerController controller = new AdminFinancialLedgerController(
                query, mock(FinancialLedgerBackfillService.class), audit);

        controller.unbalancedJournals("ETB", false, principal, PageRequest.of(0, 25));

        verify(audit).record(eq(actor), eq("FINANCIAL_REPORT_EXECUTED"), eq("FINANCIAL_REPORT"),
                isNull(), isNull(), isNull(), eq(Map.of("currency", "ETB", "page", 0,
                        "syntheticOnly", false, "pageSize", 25, "totalRows", 0L,
                        "reportId", "financial-journal-integrity",
                        "outcome", "SUCCESS")));
    }

    @Test
    void ledgerControllerRequiresStaffRoleAndExplicitPermission() throws NoSuchMethodException {
        var annotation = AdminFinancialLedgerController.class
                .getAnnotation(org.springframework.security.access.prepost.PreAuthorize.class);
        assertEquals("hasAnyRole('ADMIN','SUPPORT')", annotation.value());
        var journals = AdminFinancialLedgerController.class.getMethod("journals",
                String.class, String.class, String.class, BingoUserPrincipal.class,
                org.springframework.data.domain.Pageable.class)
                .getAnnotation(org.springframework.security.access.prepost.PreAuthorize.class);
        assertEquals("hasAuthority('FINANCE_LEDGER_VIEW')", journals.value());
    }
}
