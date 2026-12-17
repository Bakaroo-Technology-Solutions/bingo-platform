package com.bakaroo.bingo.backend.feature.accounting;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.bakaroo.bingo.backend.MySqlIntegrationTest;
import com.bakaroo.bingo.backend.feature.accounting.service.FinancialLedgerQueryService;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.PreparedStatementCreator;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest
@ActiveProfiles("test")
class FinancialLedgerIntegrityIntegrationTest extends MySqlIntegrationTest {
    @Autowired JdbcTemplate jdbc;
    @Autowired FinancialLedgerQueryService queryService;

    private String operationId;

    @BeforeEach
    void setUp() {
        operationId = "integrity-test-" + UUID.randomUUID();
        insertJournal("MISSING_LINES", "ETB");
        long unbalancedId = insertJournal("UNBALANCED", "ETB");
        insertLine(unbalancedId, 1, "BANK_CASH_ASSET", "5.00", "0.00", "ETB");
        insertLine(unbalancedId, 2, "PLAYER_WALLET_LIABILITY", "0.00", "4.00", "ETB");
        long balancedId = insertJournal("BALANCED", "ETB");
        insertLine(balancedId, 1, "BANK_CASH_ASSET", "3.00", "0.00", "ETB");
        insertLine(balancedId, 2, "PLAYER_WALLET_LIABILITY", "0.00", "3.00", "ETB");
        insertJournal("OTHER_CURRENCY", "USD");
    }

    @AfterEach
    void cleanUp() {
        jdbc.update("delete from financial_ledger_journal_lines where journal_id in "
                + "(select id from financial_ledger_journals where operation_id like ?)", operationId + "%");
        jdbc.update("delete from financial_ledger_journals where operation_id like ?", operationId + "%");
    }

    @Test
    void returnsOnlyUnbalancedAndLineLessJournalsWithExactTotalsAndCurrencyFilter() {
        var result = queryService.unbalancedJournals("ETB", PageRequest.of(0, 1));

        assertEquals(2, result.getTotalElements());
        assertEquals(1, result.getContent().size());
        assertEquals("UNBALANCED", result.getContent().getFirst().eventType());
        assertEquals(new BigDecimal("5.00"), result.getContent().getFirst().totalDebits());
        assertEquals(new BigDecimal("4.00"), result.getContent().getFirst().totalCredits());
        assertEquals(new BigDecimal("1.00"), result.getContent().getFirst().difference());
        assertEquals("DEBITS_DO_NOT_EQUAL_CREDITS", result.getContent().getFirst().exceptionReason());

        var missingLines = queryService.unbalancedJournals("USD", PageRequest.of(0, 10));
        assertEquals(1, missingLines.getTotalElements());
        assertEquals("MISSING_LINES", missingLines.getContent().getFirst().exceptionReason());
        assertEquals(BigDecimal.ZERO.setScale(2), missingLines.getContent().getFirst().difference());
    }

    private long insertJournal(String eventType, String currency) {
        String sourceId = operationId + "-" + eventType + "-" + currency;
        String eventOperationId = sourceId;
        KeyHolder keyHolder = new GeneratedKeyHolder();
        PreparedStatementCreator creator = connection -> {
            var statement = connection.prepareStatement("""
                insert into financial_ledger_journals
                    (source_type, source_id, event_type, operation_id, currency, description,
                     synthetic, posted_at, created_at)
                values ('INTEGRITY_TEST', ?, ?, ?, ?, 'isolated test fixture', false, ?, ?)
                """, java.sql.Statement.RETURN_GENERATED_KEYS);
            statement.setString(1, sourceId);
            statement.setString(2, eventType);
            statement.setString(3, eventOperationId);
            statement.setString(4, currency);
            statement.setTimestamp(5, Timestamp.from(Instant.now()));
            statement.setTimestamp(6, Timestamp.from(Instant.now()));
            return statement;
        };
        jdbc.update(creator, keyHolder);
        return keyHolder.getKey().longValue();
    }

    private void insertLine(long journalId, int line, String account, String debit, String credit, String currency) {
        jdbc.update("""
                insert into financial_ledger_journal_lines
                    (journal_id, line_number, account_code, debit_amount, credit_amount, currency)
                values (?, ?, ?, ?, ?, ?)
                """, journalId, line, account, new BigDecimal(debit), new BigDecimal(credit), currency);
    }
}
