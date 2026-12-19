package com.bakaroo.bingo.backend.feature.accounting;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.bakaroo.bingo.backend.MySqlIntegrationTest;
import com.bakaroo.bingo.backend.common.exception.ConflictException;
import com.bakaroo.bingo.backend.feature.accounting.service.FinancialLedgerLine;
import com.bakaroo.bingo.backend.feature.accounting.service.FinancialLedgerPosting;
import com.bakaroo.bingo.backend.feature.accounting.service.FinancialLedgerService;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest
@ActiveProfiles("test")
class FinancialLedgerMutationIntegrationTest extends MySqlIntegrationTest {
    @Autowired JdbcTemplate jdbc;
    @Autowired FinancialLedgerService ledger;
    @Autowired PlatformTransactionManager transactionManager;

    private String sourcePrefix;
    private TransactionTemplate transactions;

    @BeforeEach
    void setUp() {
        sourcePrefix = "ledger-mutation-" + UUID.randomUUID();
        transactions = new TransactionTemplate(transactionManager);
    }

    @AfterEach
    void cleanUp() {
        List<Long> originalIds = jdbc.queryForList("""
                select id from financial_ledger_journals
                where source_type='LEDGER_MUTATION_TEST' and source_id like ?
                """, Long.class, sourcePrefix + "%");
        if (originalIds.isEmpty()) return;

        String placeholders = String.join(",", java.util.Collections.nCopies(originalIds.size(), "?"));
        List<Long> reversalIds = jdbc.queryForList(
                "select id from financial_ledger_journals where reversal_of_journal_id in (" + placeholders + ")",
                Long.class, originalIds.toArray());
        List<Long> allIds = new ArrayList<>(originalIds);
        allIds.addAll(reversalIds);
        String allPlaceholders = String.join(",", java.util.Collections.nCopies(allIds.size(), "?"));
        jdbc.update("delete from financial_ledger_journal_lines where journal_id in (" + allPlaceholders + ")",
                allIds.toArray());
        if (!reversalIds.isEmpty()) {
            String reversalPlaceholders = String.join(",", java.util.Collections.nCopies(reversalIds.size(), "?"));
            jdbc.update("delete from financial_ledger_journals where id in (" + reversalPlaceholders + ")",
                    reversalIds.toArray());
        }
        jdbc.update("delete from financial_ledger_journals where id in (" + placeholders + ")", originalIds.toArray());
    }

    @Test
    void concurrentSameSourcePostingsCreateAtMostOneJournal() throws Exception {
        FinancialLedgerPosting posting = posting("concurrent");
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Future<Long> first = executor.submit(() -> postAfterBarrier(posting, ready, start));
            Future<Long> second = executor.submit(() -> postAfterBarrier(posting, ready, start));
            if (!ready.await(10, TimeUnit.SECONDS)) {
                throw new AssertionError("Concurrent ledger callers did not become ready");
            }
            start.countDown();
            Object firstResult = result(first);
            Object secondResult = result(second);
            assertNotNull(firstResult);
            assertNotNull(secondResult);
            if (firstResult instanceof Throwable failure) assertInstanceOf(ConflictException.class, failure);
            if (secondResult instanceof Throwable failure) assertInstanceOf(ConflictException.class, failure);

            assertEquals(1L, journalCount(posting.sourceId()));
            assertEquals(2L, lineCount(posting.sourceId()));
        } finally {
            start.countDown();
            executor.shutdownNow();
        }
    }

    @Test
    void postingReplayReturnsOriginalJournalWithoutDuplicatingLines() {
        FinancialLedgerPosting posting = posting("replay");

        Long first = transactions.execute(status -> ledger.post(posting));
        Long replay = transactions.execute(status -> ledger.post(posting));

        assertEquals(first, replay);
        assertEquals(1L, journalCount(posting.sourceId()));
        assertEquals(2L, lineCount(posting.sourceId()));
    }

    @Test
    void failedLineInsertRollsBackJournalHeaderAndCanBeRetried() {
        FinancialLedgerPosting invalid = new FinancialLedgerPosting(
                "LEDGER_MUTATION_TEST", sourcePrefix + "-rollback", "TEST_POSTING",
                sourcePrefix + "-rollback-operation", sourcePrefix + "-rollback-reference",
                "ETB", "rollback fixture", false, null, null, Instant.now(),
                List.of(
                        FinancialLedgerLine.debit("BANK_CASH_ASSET", null, new BigDecimal("10.00")),
                        FinancialLedgerLine.credit("PLAYER_WALLET_LIABILITY", Long.MAX_VALUE,
                                new BigDecimal("10.00"))));

        assertThrows(RuntimeException.class,
                () -> transactions.execute(status -> ledger.post(invalid)));
        assertEquals(0L, journalCount(invalid.sourceId()));

        Long retry = transactions.execute(status -> ledger.post(posting("rollback")));
        assertNotNull(retry);
        assertEquals(1L, journalCount(sourcePrefix + "-rollback"));
    }

    @Test
    void reversalReferencesOriginalAndReplayDoesNotCreateAnotherReversal() {
        FinancialLedgerPosting original = posting("reverse");
        Long originalId = transactions.execute(status -> ledger.post(original));
        Instant reversedAt = Instant.parse("2026-12-19T15:00:00Z");

        Long reversalId = transactions.execute(status ->
                ledger.reverse(originalId, "Audited correction", null, reversedAt));
        Long replayedReversalId = transactions.execute(status ->
                ledger.reverse(originalId, "Audited correction", null, reversedAt));

        assertEquals(reversalId, replayedReversalId);
        assertEquals(1L, jdbc.queryForObject(
                "select count(*) from financial_ledger_journals where reversal_of_journal_id=?",
                Long.class, originalId));
        assertEquals(originalId.toString(), jdbc.queryForObject(
                "select source_id from financial_ledger_journals where id=?", String.class, reversalId));
        var totals = jdbc.queryForObject("""
                select sum(l.debit_amount), sum(l.credit_amount)
                from financial_ledger_journal_lines l where l.journal_id=?
                """, (result, row) -> List.of(result.getBigDecimal(1), result.getBigDecimal(2)), reversalId);
        assertEquals(new BigDecimal("10.00"), totals.get(0));
        assertEquals(new BigDecimal("10.00"), totals.get(1));
    }

    private Long postAfterBarrier(FinancialLedgerPosting posting, CountDownLatch ready, CountDownLatch start)
            throws InterruptedException {
        ready.countDown();
        if (!start.await(10, TimeUnit.SECONDS)) {
            throw new IllegalStateException("Concurrent ledger start was not released");
        }
        return transactions.execute(status -> ledger.post(posting));
    }

    private Object result(Future<Long> future) throws Exception {
        try {
            return future.get(30, TimeUnit.SECONDS);
        } catch (ExecutionException exception) {
            return exception.getCause();
        }
    }

    private long journalCount(String sourceId) {
        return jdbc.queryForObject("""
                select count(*) from financial_ledger_journals
                where source_type='LEDGER_MUTATION_TEST' and source_id=?
                """, Long.class, sourceId);
    }

    private long lineCount(String sourceId) {
        return jdbc.queryForObject("""
                select count(*) from financial_ledger_journal_lines l
                join financial_ledger_journals j on j.id=l.journal_id
                where j.source_type='LEDGER_MUTATION_TEST' and j.source_id=?
                """, Long.class, sourceId);
    }

    private FinancialLedgerPosting posting(String suffix) {
        return new FinancialLedgerPosting(
                "LEDGER_MUTATION_TEST", sourcePrefix + "-" + suffix, "TEST_POSTING",
                sourcePrefix + "-" + suffix + "-operation", sourcePrefix + "-" + suffix + "-reference",
                "ETB", "ledger mutation integration fixture", false, null, null, Instant.now(),
                List.of(
                        FinancialLedgerLine.debit("BANK_CASH_ASSET", null, new BigDecimal("10.00")),
                        FinancialLedgerLine.credit("TICKET_SALES_REVENUE", null, new BigDecimal("10.00"))));
    }
}
