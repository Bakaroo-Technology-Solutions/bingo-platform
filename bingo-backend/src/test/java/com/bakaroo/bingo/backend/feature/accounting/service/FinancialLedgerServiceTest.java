package com.bakaroo.bingo.backend.feature.accounting.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.verifyNoInteractions;

import com.bakaroo.bingo.backend.common.exception.BadRequestException;
import com.bakaroo.bingo.backend.common.exception.ConflictException;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.jdbc.core.JdbcTemplate;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class FinancialLedgerServiceTest {
    @Mock
    private JdbcTemplate jdbc;

    private FinancialLedgerService service;

    @BeforeEach
    void setUp() {
        service = new FinancialLedgerService(jdbc);
    }

    @Test
    void rejectsUnbalancedJournalBeforeDatabaseAccess() {
        FinancialLedgerPosting posting = posting(List.of(
                FinancialLedgerLine.debit("BANK_CASH_ASSET", null, new BigDecimal("10.00")),
                FinancialLedgerLine.credit("PLAYER_WALLET_LIABILITY", 17L, new BigDecimal("9.99"))));

        ConflictException failure = assertThrows(ConflictException.class, () -> service.post(posting));

        assertEquals("LEDGER_JOURNAL_UNBALANCED", failure.getCode());
        verifyNoInteractions(jdbc);
    }

    @Test
    void acceptsBalancedTicketSaleSplitAcrossTransferableAndPromotionalWallets() {
        FinancialLedgerPosting posting = posting(List.of(
                FinancialLedgerLine.debit("PLAYER_WALLET_LIABILITY", 17L, new BigDecimal("7.00")),
                FinancialLedgerLine.debit("PLAYER_PROMOTIONAL_WALLET_LIABILITY", 17L, new BigDecimal("3.00")),
                FinancialLedgerLine.credit("TICKET_SALES_REVENUE", null, new BigDecimal("10.00"))));

        assertDoesNotThrow(() -> service.validate(posting));

        verifyNoInteractions(jdbc);
    }

    @Test
    void rejectsWalletLiabilityLineWithoutOwner() {
        FinancialLedgerPosting posting = posting(List.of(
                FinancialLedgerLine.debit("PLAYER_WALLET_LIABILITY", null, new BigDecimal("10.00")),
                FinancialLedgerLine.credit("TICKET_SALES_REVENUE", null, new BigDecimal("10.00"))));

        BadRequestException failure = assertThrows(BadRequestException.class, () -> service.post(posting));

        assertEquals("LEDGER_WALLET_OWNER_REQUIRED", failure.getCode());
        verifyNoInteractions(jdbc);
    }

    @Test
    void rejectsAmountsThatWouldRequireRounding() {
        FinancialLedgerPosting posting = posting(List.of(
                FinancialLedgerLine.debit("BANK_CASH_ASSET", null, new BigDecimal("10.001")),
                FinancialLedgerLine.credit("PLAYER_WALLET_LIABILITY", 17L, new BigDecimal("10.001"))));

        BadRequestException failure = assertThrows(BadRequestException.class, () -> service.post(posting));

        assertEquals("LEDGER_AMOUNT_PRECISION_INVALID", failure.getCode());
        verifyNoInteractions(jdbc);
    }

    @Test
    void requiresAtLeastTwoLines() {
        FinancialLedgerPosting posting = posting(List.of(
                FinancialLedgerLine.debit("BANK_CASH_ASSET", null, new BigDecimal("10.00"))));

        BadRequestException failure = assertThrows(BadRequestException.class, () -> service.post(posting));

        assertEquals("LEDGER_LINES_REQUIRED", failure.getCode());
        verifyNoInteractions(jdbc);
    }

    private FinancialLedgerPosting posting(List<FinancialLedgerLine> lines) {
        return new FinancialLedgerPosting("TEST", "test-1", "TEST_EVENT", "operation-1", null,
                "ETB", "test posting", true, null, null, Instant.parse("2026-01-01T00:00:00Z"), lines);
    }
}
