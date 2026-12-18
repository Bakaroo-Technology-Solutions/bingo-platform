package com.bakaroo.bingo.backend.feature.accounting.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.when;

import com.bakaroo.bingo.backend.common.exception.BadRequestException;
import com.bakaroo.bingo.backend.common.exception.ConflictException;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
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

    @Test
    void rejectsAnIdempotentRetryWithDifferentPostingReference() throws Exception {
        FinancialLedgerPosting original = posting(List.of(
                FinancialLedgerLine.debit("BANK_CASH_ASSET", null, new BigDecimal("10.00")),
                FinancialLedgerLine.credit("PLAYER_WALLET_LIABILITY", 17L, new BigDecimal("10.00"))));
        mockExistingJournal(original);
        FinancialLedgerPosting retry = new FinancialLedgerPosting(
                original.sourceType(), original.sourceId(), original.eventType(), original.operationId(),
                "different-reference", original.currency(), original.description(), original.synthetic(),
                original.actorUserId(), original.reversalOfJournalId(), original.postedAt(), original.lines());

        ConflictException failure = assertThrows(ConflictException.class, () -> service.post(retry));

        assertEquals("LEDGER_SOURCE_EVENT_CONFLICT", failure.getCode());
    }

    @Test
    void rejectsAnIdempotentRetryWithDifferentActor() throws Exception {
        FinancialLedgerPosting original = posting(List.of(
                FinancialLedgerLine.debit("BANK_CASH_ASSET", null, new BigDecimal("10.00")),
                FinancialLedgerLine.credit("PLAYER_WALLET_LIABILITY", 17L, new BigDecimal("10.00"))));
        mockExistingJournal(original);
        FinancialLedgerPosting retry = new FinancialLedgerPosting(
                original.sourceType(), original.sourceId(), original.eventType(), original.operationId(),
                original.postingReference(), original.currency(), original.description(), original.synthetic(),
                99L, original.reversalOfJournalId(), original.postedAt(), original.lines());

        ConflictException failure = assertThrows(ConflictException.class, () -> service.post(retry));

        assertEquals("LEDGER_SOURCE_EVENT_CONFLICT", failure.getCode());
    }

    @Test
    void assessmentReportsMetadataAndLineMismatchReasons() throws Exception {
        FinancialLedgerPosting original = posting(List.of(
                FinancialLedgerLine.debit("BANK_CASH_ASSET", null, new BigDecimal("10.00")),
                FinancialLedgerLine.credit("PLAYER_WALLET_LIABILITY", 17L, new BigDecimal("10.00"))));
        mockExistingJournal(original);
        FinancialLedgerPosting retry = new FinancialLedgerPosting(original.sourceType(), original.sourceId(),
                original.eventType(), original.operationId(), original.postingReference(), original.currency(),
                "different description", original.synthetic(), original.actorUserId(),
                original.reversalOfJournalId(), original.postedAt(), List.of(
                        FinancialLedgerLine.debit("BANK_CASH_ASSET", null, new BigDecimal("9.00")),
                        FinancialLedgerLine.credit("PLAYER_WALLET_LIABILITY", 17L, new BigDecimal("9.00"))));

        JournalAssessment assessment = service.assess(retry);

        assertEquals(JournalAssessment.Status.CONFLICTING, assessment.status());
        assertTrue(assessment.mismatchReasons().contains("description differs"));
        assertTrue(assessment.mismatchReasons().contains("debit/credit lines differ"));
    }

    @SuppressWarnings({ "rawtypes", "unchecked" })
    private void mockExistingJournal(FinancialLedgerPosting existing) throws Exception {
        doAnswer(invocation -> {
            String sql = invocation.getArgument(0);
            RowMapper mapper = invocation.getArgument(1);
            if (sql.contains("from financial_ledger_journals")) {
                ResultSet result = org.mockito.Mockito.mock(ResultSet.class);
                when(result.getLong("id")).thenReturn(41L);
                when(result.getString("source_type")).thenReturn(existing.sourceType());
                when(result.getString("source_id")).thenReturn(existing.sourceId());
                when(result.getString("event_type")).thenReturn(existing.eventType());
                when(result.getString("operation_id")).thenReturn(existing.operationId());
                when(result.getString("posting_reference")).thenReturn(existing.postingReference());
                when(result.getString("currency")).thenReturn(existing.currency());
                when(result.getString("description")).thenReturn(existing.description());
                when(result.getBoolean("synthetic")).thenReturn(existing.synthetic());
                when(result.getObject("actor_user_id")).thenReturn(existing.actorUserId());
                when(result.getObject("reversal_of_journal_id")).thenReturn(existing.reversalOfJournalId());
                when(result.getTimestamp("posted_at")).thenReturn(Timestamp.from(existing.postedAt()));
                return List.of(mapper.mapRow(result, 0));
            }
            if (sql.contains("from financial_ledger_journal_lines")) {
                java.util.ArrayList<Object> rows = new java.util.ArrayList<>();
                for (FinancialLedgerLine line : existing.lines()) {
                    ResultSet result = org.mockito.Mockito.mock(ResultSet.class);
                    when(result.getString("account_code")).thenReturn(line.accountCode());
                    when(result.getObject("wallet_owner_id")).thenReturn(line.walletOwnerId());
                    when(result.getBigDecimal("debit_amount")).thenReturn(line.debitAmount());
                    when(result.getBigDecimal("credit_amount")).thenReturn(line.creditAmount());
                    rows.add(mapper.mapRow(result, rows.size()));
                }
                return rows;
            }
            throw new AssertionError("Unexpected ledger query: " + sql);
        }).when(jdbc).query(anyString(), any(RowMapper.class), any(Object[].class));
    }

    private FinancialLedgerPosting posting(List<FinancialLedgerLine> lines) {
        return new FinancialLedgerPosting("TEST", "test-1", "TEST_EVENT", "operation-1", null,
                "ETB", "test posting", true, null, null, Instant.parse("2026-01-01T00:00:00Z"), lines);
    }
}
