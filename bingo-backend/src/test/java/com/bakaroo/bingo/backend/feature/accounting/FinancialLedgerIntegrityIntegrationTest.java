package com.bakaroo.bingo.backend.feature.accounting;

import com.bakaroo.bingo.backend.feature.user.entity.UserIdentityType;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.bakaroo.bingo.backend.MySqlIntegrationTest;
import com.bakaroo.bingo.backend.feature.accounting.service.FinancialLedgerQueryService;
import com.bakaroo.bingo.backend.feature.user.entity.AccountStatus;
import com.bakaroo.bingo.backend.feature.user.entity.User;
import com.bakaroo.bingo.backend.feature.user.entity.UserRole;
import com.bakaroo.bingo.backend.feature.user.repository.UserRepository;
import com.bakaroo.bingo.backend.feature.wallet.entity.Wallet;
import com.bakaroo.bingo.backend.feature.wallet.repository.WalletRepository;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Locale;
import java.util.Set;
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
    @Autowired UserRepository users;
    @Autowired WalletRepository wallets;

    private String operationId;
    private Long reconciliationUserId;

    @BeforeEach
    void setUp() {
        operationId = "integrity-test-" + UUID.randomUUID();
        insertJournal("MISSING_LINES", "ETB");
        long unbalancedId = insertJournal("UNBALANCED", "ETB");
        insertLine(unbalancedId, 1, "BANK_CASH_ASSET", "5.00", "0.00", "ETB");
        insertLine(unbalancedId, 2, "PLAYER_WALLET_LIABILITY", "0.00", "4.00", "ETB");
        long syntheticId = insertJournal("SYNTHETIC_UNBALANCED", "ETB", true);
        insertLine(syntheticId, 1, "BANK_CASH_ASSET", "2.00", "0.00", "ETB");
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
        if (reconciliationUserId != null) {
            jdbc.update("delete from wallets where owner_id=?", reconciliationUserId);
            jdbc.update("delete from users where id=?", reconciliationUserId);
        }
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

        var synthetic = queryService.unbalancedJournals("ETB", true, PageRequest.of(0, 10));
        assertEquals(1, synthetic.getTotalElements());
        assertEquals("SYNTHETIC_UNBALANCED", synthetic.getContent().getFirst().eventType());
    }

    @Test
    void reconciliationSeparatesWalletBucketsAndFindsLedgerOnlyCurrencyRows() {
        User player = createPlayer();
        reconciliationUserId = player.getId();
        Wallet wallet = Wallet.create(player, "ETB");
        wallet.setAvailableBalance(new BigDecimal("5.00"));
        wallet.setPromotionalBalance(new BigDecimal("1.00"));
        wallets.saveAndFlush(wallet);

        long etbJournal = insertJournal("WALLET_RECONCILIATION_ETB", "ETB");
        insertWalletLiabilityLines(etbJournal, player.getId(), "ETB", "3.00", "2.00");
        long usdJournal = insertJournal("WALLET_RECONCILIATION_USD", "USD");
        insertWalletLiabilityLines(usdJournal, player.getId(), "USD", "4.00", "0.00");

        var etb = queryService.reconcileWallets("ETB", PageRequest.of(0, 100)).getContent().stream()
                .filter(row -> row.playerId().equals(player.getId()))
                .findFirst().orElseThrow();
        assertEquals(true, etb.walletExists());
        assertEquals(true, etb.ledgerEntriesExist());
        assertEquals(new BigDecimal("2.00"), etb.transferableDifference());
        assertEquals(new BigDecimal("-1.00"), etb.promotionalDifference());

        var usd = queryService.reconcileWallets("USD", PageRequest.of(0, 100)).getContent().stream()
                .filter(row -> row.playerId().equals(player.getId()))
                .findFirst().orElseThrow();
        assertEquals(false, usd.walletExists());
        assertEquals(true, usd.ledgerEntriesExist());
        assertEquals(new BigDecimal("0.00"), usd.walletTransferableBalance());
        assertEquals(new BigDecimal("4.00"), usd.ledgerTransferableBalance());
        assertEquals(new BigDecimal("-4.00"), usd.transferableDifference());
    }

    private User createPlayer() {
        long suffix = Math.floorMod(UUID.randomUUID().getLeastSignificantBits(), 100_000_000L);
        String phone = String.format(Locale.ROOT, "2519%08d", suffix);
        return users.saveAndFlush(User.create(phone,
                "Ledger reconcile " + UUID.randomUUID().toString().substring(0, 8),
                "integration-test-hash", AccountStatus.ACTIVE, UserIdentityType.PLAYER,
                Set.of(UserRole.PLAYER), Instant.now()));
    }

    private long insertJournal(String eventType, String currency) {
        return insertJournal(eventType, currency, false);
    }

    private long insertJournal(String eventType, String currency, boolean synthetic) {
        String sourceId = operationId + "-" + eventType + "-" + currency;
        String eventOperationId = sourceId;
        KeyHolder keyHolder = new GeneratedKeyHolder();
        PreparedStatementCreator creator = connection -> {
            var statement = connection.prepareStatement("""
                insert into financial_ledger_journals
                    (source_type, source_id, event_type, operation_id, currency, description,
                     synthetic, posted_at, created_at)
                values ('INTEGRITY_TEST', ?, ?, ?, ?, 'isolated test fixture', ?, ?, ?)
                """, java.sql.Statement.RETURN_GENERATED_KEYS);
            statement.setString(1, sourceId);
            statement.setString(2, eventType);
            statement.setString(3, eventOperationId);
            statement.setString(4, currency);
            statement.setBoolean(5, synthetic);
            statement.setTimestamp(6, Timestamp.from(Instant.now()));
            statement.setTimestamp(7, Timestamp.from(Instant.now()));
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

    private void insertWalletLiabilityLines(long journalId, Long playerId, String currency,
            String transferable, String promotional) {
        BigDecimal transferableAmount = new BigDecimal(transferable);
        BigDecimal promotionalAmount = new BigDecimal(promotional);
        jdbc.update("""
                insert into financial_ledger_journal_lines
                    (journal_id, line_number, account_code, wallet_owner_id, debit_amount, credit_amount, currency)
                values (?, 1, 'BANK_CASH_ASSET', null, ?, 0.00, ?),
                       (?, 2, 'PLAYER_WALLET_LIABILITY', ?, 0.00, ?, ?)
                """, journalId, transferableAmount.add(promotionalAmount), currency,
                journalId, playerId, transferableAmount, currency);
        if (promotionalAmount.signum() > 0) {
            jdbc.update("""
                    insert into financial_ledger_journal_lines
                        (journal_id, line_number, account_code, wallet_owner_id, debit_amount, credit_amount, currency)
                    values (?, 3, 'PLAYER_PROMOTIONAL_WALLET_LIABILITY', ?, 0.00, ?, ?)
                    """, journalId, playerId, promotionalAmount, currency);
        }
    }
}
