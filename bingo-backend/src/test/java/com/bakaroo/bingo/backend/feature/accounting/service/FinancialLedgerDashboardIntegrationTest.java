package com.bakaroo.bingo.backend.feature.accounting.service;

import com.bakaroo.bingo.backend.feature.auth.permission.StaffRoleTemplate;
import com.bakaroo.bingo.backend.feature.auth.permission.StaffRoleRepository;

import com.bakaroo.bingo.backend.MySqlIntegrationTest;
import com.bakaroo.bingo.backend.feature.user.entity.AccountStatus;
import com.bakaroo.bingo.backend.feature.user.entity.User;
import com.bakaroo.bingo.backend.feature.user.entity.UserIdentityType;
import com.bakaroo.bingo.backend.feature.user.entity.UserRole;
import com.bakaroo.bingo.backend.feature.user.repository.UserRepository;
import com.bakaroo.bingo.backend.feature.wallet.entity.Wallet;
import com.bakaroo.bingo.backend.feature.wallet.entity.WithdrawalApprovalReason;
import com.bakaroo.bingo.backend.feature.wallet.entity.WithdrawalRejectionReason;
import com.bakaroo.bingo.backend.feature.wallet.entity.WithdrawalRequest;
import com.bakaroo.bingo.backend.feature.wallet.repository.WithdrawalRequestRepository;
import com.bakaroo.bingo.backend.feature.wallet.repository.WalletRepository;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@Transactional
class FinancialLedgerDashboardIntegrationTest extends MySqlIntegrationTest {
    @Autowired JdbcTemplate jdbc;
    @Autowired FinancialLedgerQueryService query;
    @Autowired UserRepository users;
    @Autowired StaffRoleRepository staffRoleRepository;
    @Autowired WithdrawalRequestRepository withdrawals;
    @Autowired WalletRepository wallets;

    @Test
    void countsWalletBalancesThatDifferFromTheirLedgerLiabilities() {
        Instant now = Instant.parse("2037-01-01T21:00:00Z");
        long baseline = query.walletReconciliationExceptionCount();
        User player = createUser("Wallet reconciliation player", UserRole.PLAYER, now);
        Wallet wallet = Wallet.create(player, "ETB");
        wallet.setAvailableBalance(new BigDecimal("100.00"));
        wallet = wallets.saveAndFlush(wallet);

        assertThat(query.walletReconciliationExceptionCount()).isEqualTo(baseline + 1);

        postWalletJournal(player.getId(), UUID.randomUUID().toString(), now, "100.00");
        assertThat(query.walletReconciliationExceptionCount()).isEqualTo(baseline);

        wallet.setAvailableBalance(new BigDecimal("110.00"));
        wallets.saveAndFlush(wallet);
        assertThat(query.walletReconciliationExceptionCount()).isEqualTo(baseline + 1);
    }

    @Test
    void reconcilesDailyFlowsWithRefundsReversalsPromotionsAndAddisBoundary() {
        Instant start = Instant.parse("2037-01-01T21:00:00Z"); // January 2 midnight in Addis Ababa
        String key = UUID.randomUUID().toString();
        var pendingBefore = query.dashboardOverviewAt(start.plusSeconds(3600)).pendingWithdrawals();
        User player = createUser("Dashboard finance player", UserRole.PLAYER, start);
        User maker = createStaffUser("Dashboard finance maker", StaffRoleTemplate.FINANCE_OFFICER, start);
        User checker = createStaffUser("Dashboard finance checker", StaffRoleTemplate.FINANCE_APPROVER, start);
        WithdrawalRequest pendingRequest = withdrawals.saveAndFlush(withdrawal(player, "30.00", start));
        WithdrawalRequest completionPendingRequest = withdrawal(player, "40.00", start);
        completionPendingRequest.requestCompletion(maker, "DASH-" + key + "-pending",
                "DASH" + key.replace("-", "").substring(0, 20), "TELEBIRR", "Fixture payment evidence",
                "Fixture completion pending", WithdrawalApprovalReason.PAYMENT_CONFIRMED, start);
        completionPendingRequest = withdrawals.saveAndFlush(completionPendingRequest);
        WithdrawalRequest completedRequest = withdrawal(player, "25.00", start);
        String completedReference = "DASH-" + key + "-completed";
        completedRequest.requestCompletion(maker, completedReference, completedReference.replace("-", ""),
                "TELEBIRR", "Fixture payment evidence", "Fixture completed payout",
                WithdrawalApprovalReason.PAYMENT_CONFIRMED, start);
        completedRequest.complete(checker, null, start);
        completedRequest = withdrawals.saveAndFlush(completedRequest);
        WithdrawalRequest rejectedRequest = withdrawal(player, "90.00", start);
        rejectedRequest.reject(checker, WithdrawalRejectionReason.OTHER, "Fixture rejected payout", start);
        withdrawals.saveAndFlush(rejectedRequest);

        post(key + "-deposit", "DEPOSIT_CLAIM", "DEPOSIT_CREDIT", start, false, null,
                "BANK_CASH_ASSET", "PLAYER_WALLET_LIABILITY", "100.00");
        long reversedDeposit = post(key + "-reversed-deposit", "DEPOSIT_CLAIM", "DEPOSIT_CREDIT",
                start.plusSeconds(10), false, null, "BANK_CASH_ASSET", "PLAYER_WALLET_LIABILITY", "50.00");
        post(String.valueOf(reversedDeposit), "LEDGER_REVERSAL", "FULL_REVERSAL", start.plusSeconds(20), false,
                reversedDeposit, "PLAYER_WALLET_LIABILITY", "BANK_CASH_ASSET", "50.00");
        post(key + "-synthetic", "DEPOSIT_CLAIM", "DEPOSIT_CREDIT", start.plusSeconds(30), true, null,
                "BANK_CASH_ASSET", "PLAYER_WALLET_LIABILITY", "70.00");
        post(key + "-sale", "BINGO_TICKET", "TICKET_SALE", start.plusSeconds(40), false, null,
                "PLAYER_WALLET_LIABILITY", "TICKET_SALES_REVENUE", "20.00");
        post(key + "-promotional-sale", "BINGO_TICKET", "TICKET_SALE", start.plusSeconds(50), false, null,
                "PLAYER_PROMOTIONAL_WALLET_LIABILITY", "TICKET_SALES_REVENUE", "10.00");
        post(key + "-promotional-grant", "SIGNUP_REWARD_GRANT", "PROMOTIONAL_REWARD_GRANTED",
                start.plusSeconds(55), false, null,
                "PROMOTIONAL_REWARD_EXPENSE", "PLAYER_PROMOTIONAL_WALLET_LIABILITY", "50.00");
        long refundedSale = post(key + "-refunded-sale", "BINGO_TICKET", "TICKET_SALE",
                start.plusSeconds(60), false, null,
                "PLAYER_WALLET_LIABILITY", "TICKET_SALES_REVENUE", "5.00");
        post(String.valueOf(refundedSale), "LEDGER_REVERSAL", "FULL_REVERSAL", start.plusSeconds(70), false,
                refundedSale, "TICKET_SALES_REVENUE", "PLAYER_WALLET_LIABILITY", "5.00");
        post(key + "-unpaid-prize", "PRIZE_ENTITLEMENT", "PRIZE_ENTITLEMENT_CREATED",
                start.plusSeconds(80), false, null, "PRIZE_EXPENSE", "PRIZE_PAYABLE", "4.00");
        post(key + "-paid-prize-accrual", "PRIZE_ENTITLEMENT", "PRIZE_ENTITLEMENT_CREATED",
                start.plusSeconds(90), false, null, "PRIZE_EXPENSE", "PRIZE_PAYABLE", "6.00");
        post(key + "-paid-prize", "PRIZE_ENTITLEMENT", "PRIZE_WALLET_CREDIT",
                start.plusSeconds(100), false, null, "PRIZE_PAYABLE", "PLAYER_WALLET_LIABILITY", "6.00");
        post(pendingRequest.getId().toString(), "WALLET_WITHDRAWAL", "WITHDRAWAL_REQUEST",
                start.plusSeconds(110), false, null, "PLAYER_WALLET_LIABILITY", "WITHDRAWAL_PAYABLE", "30.00");
        post(completionPendingRequest.getId().toString(), "WALLET_WITHDRAWAL", "WITHDRAWAL_PAYMENT_SUBMITTED",
                start.plusSeconds(115), false, null, "WITHDRAWAL_PAYABLE", "WITHDRAWAL_SUSPENSE", "40.00");
        post(completedRequest.getId().toString(), "WALLET_WITHDRAWAL", "WITHDRAWAL_PAYMENT_COMPLETED",
                start.plusSeconds(120), false, null, "WITHDRAWAL_SUSPENSE", "BANK_CASH_ASSET", "25.00");
        post(key + "-transfer", "WALLET_TRANSFER", "WALLET_TRANSFER",
                start.plusSeconds(130), false, null,
                "PLAYER_WALLET_LIABILITY", "PLAYER_WALLET_LIABILITY", "12.00");
        post(key + "-outside-day", "BINGO_TICKET", "TICKET_SALE", start.minusNanos(1_000), false, null,
                "PLAYER_WALLET_LIABILITY", "TICKET_SALES_REVENUE", "99.00");

        var result = query.dashboardOverviewAt(start.plusSeconds(3600));

        assertThat(result.verifiedDepositsToday().count()).isEqualTo(1);
        assertThat(result.verifiedDepositsToday().amount()).isEqualTo("100.00");
        assertThat(result.completedWithdrawalsToday().count()).isEqualTo(1);
        assertThat(result.completedWithdrawalsToday().amount()).isEqualTo("25.00");
        assertThat(result.pendingWithdrawals().count() - pendingBefore.count()).isEqualTo(2);
        assertThat(new BigDecimal(result.pendingWithdrawals().amount())
                .subtract(new BigDecimal(pendingBefore.amount()))).isEqualTo(new BigDecimal("70.00"));
        assertThat(result.ticketSalesToday().count()).isEqualTo(3);
        assertThat(result.ticketSalesToday().amount()).isEqualTo("35.00");
        assertThat(result.refundsToday().count()).isEqualTo(1);
        assertThat(result.refundsToday().amount()).isEqualTo("5.00");
        assertThat(result.prizesPaidToday().count()).isEqualTo(1);
        assertThat(result.prizesPaidToday().amount()).isEqualTo("6.00");
        assertThat(result.grossGamingRevenue()).isEqualTo("20.00"); // 35 sales - 5 refund - 10 accrued prizes
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> post(key + "-sale", "BINGO_TICKET",
                "TICKET_SALE", start.plusSeconds(140), false, null,
                "PLAYER_WALLET_LIABILITY", "TICKET_SALES_REVENUE", "20.00"))
                .isInstanceOf(org.springframework.dao.DuplicateKeyException.class);
    }

    private User createUser(String name, UserRole role, Instant now) {
        long suffix = Math.floorMod(UUID.randomUUID().getLeastSignificantBits(), 100_000_000L);
        String phone = String.format(Locale.ROOT, "2519%08d", suffix);
        return users.saveAndFlush(User.create(phone, name + " " + UUID.randomUUID().toString().substring(0, 8),
                "integration-test-hash", AccountStatus.ACTIVE, Set.of(role), now));
    }

    private User createStaffUser(String name, StaffRoleTemplate role, Instant now) {
        long suffix = Math.floorMod(UUID.randomUUID().getLeastSignificantBits(), 100_000_000L);
        String phone = String.format(Locale.ROOT, "2519%08d", suffix);
        User user = User.create(phone, name + " " + UUID.randomUUID().toString().substring(0, 8),
                "integration-test-hash", AccountStatus.ACTIVE, UserIdentityType.STAFF, Set.of(), now);
        user.replaceStaffRoles(Set.copyOf(staffRoleRepository.findAllById(Set.of(role.name()))));
        return users.saveAndFlush(user);
    }

    private WithdrawalRequest withdrawal(User player, String amount, Instant now) {
        return WithdrawalRequest.create(player, UUID.randomUUID().toString(), new BigDecimal(amount), "ETB",
                "TELEBIRR", "Dashboard finance fixture", "251911000000", null, null, now);
    }

    private long post(String sourceId, String sourceType, String eventType, Instant at, boolean synthetic,
            Long reversalOf, String debitAccount, String creditAccount, String amount) {
        jdbc.update("""
                insert into financial_ledger_journals
                  (source_type, source_id, event_type, currency, description, synthetic,
                   reversal_of_journal_id, posted_at, created_at)
                values (?, ?, ?, 'ETB', 'dashboard integration test', ?, ?, ?, ?)
                """, sourceType, sourceId, eventType, synthetic, reversalOf, Timestamp.from(at), Timestamp.from(at));
        Long id = jdbc.queryForObject("select last_insert_id()", Long.class);
        if (id == null) throw new IllegalStateException("Test journal ID unavailable");
        BigDecimal value = new BigDecimal(amount);
        jdbc.update("""
                insert into financial_ledger_journal_lines
                  (journal_id, line_number, account_code, debit_amount, credit_amount, currency)
                values (?, 1, ?, ?, 0.00, 'ETB'), (?, 2, ?, 0.00, ?, 'ETB')
                """, id, debitAccount, value, id, creditAccount, value);
        return id;
    }

    private void postWalletJournal(long ownerId, String sourceId, Instant at, String amount) {
        jdbc.update("""
                insert into financial_ledger_journals
                  (source_type, source_id, event_type, currency, description, synthetic, posted_at, created_at)
                values ('WALLET_RECONCILIATION_TEST', ?, 'WALLET_CREDIT', 'ETB',
                        'wallet reconciliation integration test', false, ?, ?)
                """, sourceId, Timestamp.from(at), Timestamp.from(at));
        Long id = jdbc.queryForObject("select last_insert_id()", Long.class);
        if (id == null) throw new IllegalStateException("Test journal ID unavailable");
        BigDecimal value = new BigDecimal(amount);
        jdbc.update("""
                insert into financial_ledger_journal_lines
                  (journal_id, line_number, account_code, debit_amount, credit_amount, currency)
                values (?, 1, 'BANK_CASH_ASSET', ?, 0.00, 'ETB')
                """, id, value);
        jdbc.update("""
                insert into financial_ledger_journal_lines
                  (journal_id, line_number, account_code, wallet_owner_id, debit_amount, credit_amount, currency)
                values (?, 2, 'PLAYER_WALLET_LIABILITY', ?, 0.00, ?, 'ETB')
                """, id, ownerId, value);
    }
}
