package com.bakaroo.bingo.backend.feature.accounting.service;

import com.bakaroo.bingo.backend.common.exception.BadRequestException;
import com.bakaroo.bingo.backend.common.exception.NotFoundException;
import com.bakaroo.bingo.backend.feature.accounting.dto.FinancialLedgerJournalDetailResponse;
import com.bakaroo.bingo.backend.feature.accounting.dto.FinancialLedgerJournalLineResponse;
import com.bakaroo.bingo.backend.feature.accounting.dto.FinancialLedgerJournalSummary;
import com.bakaroo.bingo.backend.feature.accounting.dto.FinancialLedgerTrialBalanceItem;
import com.bakaroo.bingo.backend.feature.accounting.dto.FinancialLedgerTrialBalanceResponse;
import com.bakaroo.bingo.backend.feature.accounting.dto.WalletLedgerReconciliationItem;
import com.bakaroo.bingo.backend.feature.accounting.dto.FinancialLedgerIntegrityItem;
import com.bakaroo.bingo.backend.feature.accounting.dto.DashboardFinancialMetric;
import com.bakaroo.bingo.backend.feature.accounting.dto.DashboardFinancialOverviewResponse;
import com.bakaroo.bingo.backend.feature.accounting.dto.DashboardFinancialTrendDay;
import com.bakaroo.bingo.backend.feature.accounting.dto.DashboardFinancialTrendsResponse;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class FinancialLedgerQueryService {
    private static final int MAX_PAGE_SIZE = 100;
    private static final ZoneId DASHBOARD_BUSINESS_ZONE = ZoneId.of("Africa/Addis_Ababa");
    private static final String WALLET_RECONCILIATION_CTES = """
            with wallet_balances as (
                select owner_id, currency, available_balance, promotional_balance
                from wallets
                where (:currency is null or currency=:currency)
            ),
            ledger_balances as (
                select l.wallet_owner_id as owner_id, l.currency,
                       sum(case when l.account_code='PLAYER_WALLET_LIABILITY'
                           then l.credit_amount-l.debit_amount else 0 end) as transferable,
                       sum(case when l.account_code='PLAYER_PROMOTIONAL_WALLET_LIABILITY'
                           then l.credit_amount-l.debit_amount else 0 end) as promotional,
                       count(*) as ledger_line_count
                from financial_ledger_journal_lines l
                join financial_ledger_journals j on j.id=l.journal_id
                where l.wallet_owner_id is not null
                  and l.account_code in ('PLAYER_WALLET_LIABILITY', 'PLAYER_PROMOTIONAL_WALLET_LIABILITY')
                  and j.synthetic=false
                  and (:currency is null or l.currency=:currency)
                group by l.wallet_owner_id, l.currency
            ),
            reconciliation_keys as (
                select owner_id, currency from wallet_balances
                union
                select owner_id, currency from ledger_balances
            )
            """;

    // Shared with the daily series so financial charts and KPI totals use identical posting rules.
    private static final String FLOW_COLUMNS = """
                  count(distinct case when j.source_type='DEPOSIT_CLAIM' and j.event_type='DEPOSIT_CREDIT'
                    and j.synthetic=false and reversal.id is null then j.id end) as deposit_count,
                  coalesce(sum(case when j.source_type='DEPOSIT_CLAIM' and j.event_type='DEPOSIT_CREDIT'
                    and j.synthetic=false and reversal.id is null and l.account_code='PLAYER_WALLET_LIABILITY'
                    then l.credit_amount else 0 end), 0.00) as deposit_amount,
                  count(distinct case when j.source_type='WALLET_WITHDRAWAL'
                    and j.event_type='WITHDRAWAL_PAYMENT_COMPLETED' and reversal.id is null then j.id end)
                    as withdrawal_count,
                  coalesce(sum(case when j.source_type='WALLET_WITHDRAWAL'
                    and j.event_type='WITHDRAWAL_PAYMENT_COMPLETED' and reversal.id is null
                    and l.account_code='BANK_CASH_ASSET' then l.credit_amount else 0 end), 0.00)
                    as withdrawal_amount,
                  count(distinct case when j.source_type='BINGO_TICKET' and j.event_type='TICKET_SALE'
                    then j.id end) as sale_count,
                  coalesce(sum(case when j.source_type='BINGO_TICKET' and j.event_type='TICKET_SALE'
                    and l.account_code='TICKET_SALES_REVENUE' then l.credit_amount else 0 end), 0.00)
                    as sale_amount,
                  count(distinct case when j.source_type='PRIZE_ENTITLEMENT'
                    and j.event_type='PRIZE_WALLET_CREDIT' and reversal.id is null then j.id end)
                    as prize_count,
                  coalesce(sum(case when j.source_type='PRIZE_ENTITLEMENT'
                    and j.event_type='PRIZE_WALLET_CREDIT' and reversal.id is null
                    and l.account_code='PLAYER_WALLET_LIABILITY' then l.credit_amount else 0 end), 0.00)
                    as prize_amount,
                  count(distinct case when j.source_type='LEDGER_REVERSAL' and j.event_type='FULL_REVERSAL'
                    and original.source_type='BINGO_TICKET' and original.event_type='TICKET_SALE'
                    then j.id end) as refund_count,
                  coalesce(sum(case when j.source_type='LEDGER_REVERSAL' and j.event_type='FULL_REVERSAL'
                    and original.source_type='BINGO_TICKET' and original.event_type='TICKET_SALE'
                    and l.account_code='TICKET_SALES_REVENUE' then l.debit_amount else 0 end), 0.00)
                    as refund_amount,
                  coalesce(sum(case when l.account_code in ('TICKET_SALES_REVENUE', 'PRIZE_EXPENSE')
                    then l.credit_amount-l.debit_amount else 0 end), 0.00) as gross_gaming_revenue
                """;

    private final NamedParameterJdbcTemplate jdbc;

    public FinancialLedgerQueryService(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional(readOnly = true)
    public DashboardFinancialOverviewResponse dashboardOverview() {
        return dashboardOverviewAt(Instant.now());
    }

    /** Daily flows use journal posting time; balances and pending requests are current snapshots. */
    DashboardFinancialOverviewResponse dashboardOverviewAt(Instant now) {
        LocalDate businessDate = now.atZone(DASHBOARD_BUSINESS_ZONE).toLocalDate();
        Instant from = businessDate.atStartOfDay(DASHBOARD_BUSINESS_ZONE).toInstant();
        Instant to = businessDate.plusDays(1).atStartOfDay(DASHBOARD_BUSINESS_ZONE).toInstant();
        MapSqlParameterSource parameters = new MapSqlParameterSource()
                .addValue("from", Timestamp.from(from))
                .addValue("to", Timestamp.from(to))
                .addValue("currency", "ETB");
        var flows = jdbc.queryForObject("""
                select
                """ + FLOW_COLUMNS + """
                from financial_ledger_journals j
                join financial_ledger_journal_lines l on l.journal_id=j.id
                left join financial_ledger_journals original on original.id=j.reversal_of_journal_id
                left join financial_ledger_journals reversal on reversal.reversal_of_journal_id=j.id
                where j.posted_at>=:from and j.posted_at<:to and j.currency=:currency
                  and j.synthetic=false
                """, parameters, (result, row) -> new FinancialFlows(
                new DashboardFinancialMetric(result.getLong("deposit_count"), money(result.getBigDecimal("deposit_amount"))),
                new DashboardFinancialMetric(result.getLong("withdrawal_count"), money(result.getBigDecimal("withdrawal_amount"))),
                new DashboardFinancialMetric(result.getLong("sale_count"), money(result.getBigDecimal("sale_amount"))),
                new DashboardFinancialMetric(result.getLong("prize_count"), money(result.getBigDecimal("prize_amount"))),
                new DashboardFinancialMetric(result.getLong("refund_count"), money(result.getBigDecimal("refund_amount"))),
                money(result.getBigDecimal("gross_gaming_revenue"))));
        var pending = jdbc.queryForObject("""
                select count(*) as pending_count, coalesce(sum(amount), 0.00) as pending_amount
                from wallet_withdrawal_requests
                where currency=:currency and status in ('PENDING', 'COMPLETION_PENDING')
                """, parameters, (result, row) -> new DashboardFinancialMetric(
                result.getLong("pending_count"), money(result.getBigDecimal("pending_amount"))));
        var wallets = jdbc.queryForObject("""
                select coalesce(sum(available_balance), 0.00) as transferable,
                       coalesce(sum(promotional_balance), 0.00) as promotional
                from wallets where currency=:currency
                """, parameters, (result, row) -> new WalletBalances(
                result.getBigDecimal("transferable"), result.getBigDecimal("promotional")));
        if (flows == null || pending == null || wallets == null) {
            throw new IllegalStateException("Financial dashboard aggregates are unavailable");
        }
        return new DashboardFinancialOverviewResponse(now, DASHBOARD_BUSINESS_ZONE.getId(), "ETB",
                flows.deposits(), flows.withdrawals(), flows.sales(), flows.prizes(), flows.refunds(), pending,
                money(wallets.transferable().add(wallets.promotional())), money(wallets.transferable()),
                money(wallets.promotional()), flows.grossGamingRevenue(),
                "NET_TICKET_SALES_LESS_ACCRUED_PRIZE_EXPENSE");
    }

    /** Daily journal flows, grouped by the Addis Ababa business date of posting. */
    @Transactional(readOnly = true)
    public DashboardFinancialTrendsResponse dashboardTrends(int days) {
        return dashboardTrendsAt(days, Instant.now());
    }

    DashboardFinancialTrendsResponse dashboardTrendsAt(int days, Instant now) {
        if (days != 7 && days != 30 && days != 90) {
            throw new BadRequestException("INVALID_TREND_RANGE", "Dashboard range must be 7, 30 or 90 days");
        }
        LocalDate today = now.atZone(DASHBOARD_BUSINESS_ZONE).toLocalDate();
        LocalDate first = today.minusDays(days - 1L);
        MapSqlParameterSource parameters = new MapSqlParameterSource()
                .addValue("from", Timestamp.from(first.atStartOfDay(DASHBOARD_BUSINESS_ZONE).toInstant()))
                .addValue("to", Timestamp.from(today.plusDays(1).atStartOfDay(DASHBOARD_BUSINESS_ZONE).toInstant()))
                .addValue("currency", "ETB");
        // All configured JDBC connections use UTC; Africa/Addis_Ababa is UTC+03 without DST.
        String sql = "select date(date_add(j.posted_at, interval 3 hour)) as business_date,\n"
                + FLOW_COLUMNS + """
                from financial_ledger_journals j
                join financial_ledger_journal_lines l on l.journal_id=j.id
                left join financial_ledger_journals original on original.id=j.reversal_of_journal_id
                left join financial_ledger_journals reversal on reversal.reversal_of_journal_id=j.id
                where j.posted_at>=:from and j.posted_at<:to and j.currency=:currency
                  and j.synthetic=false
                group by business_date
                """;
        Map<LocalDate, DashboardFinancialTrendDay> byDate = new HashMap<>();
        jdbc.query(sql, parameters, rs -> {
            LocalDate date = rs.getDate("business_date").toLocalDate();
            byDate.put(date, new DashboardFinancialTrendDay(date,
                    money(rs.getBigDecimal("deposit_amount")), money(rs.getBigDecimal("withdrawal_amount")),
                    money(rs.getBigDecimal("sale_amount")), money(rs.getBigDecimal("prize_amount"))));
        });
        List<DashboardFinancialTrendDay> daily = new ArrayList<>(days);
        for (LocalDate day = first; !day.isAfter(today); day = day.plusDays(1)) {
            daily.add(byDate.getOrDefault(day, new DashboardFinancialTrendDay(day, "0.00", "0.00", "0.00", "0.00")));
        }
        return new DashboardFinancialTrendsResponse(now, DASHBOARD_BUSINESS_ZONE.getId(), "ETB", days, daily);
    }

    private static String money(BigDecimal amount) {
        return amount.setScale(2).toPlainString();
    }

    private record FinancialFlows(DashboardFinancialMetric deposits, DashboardFinancialMetric withdrawals,
            DashboardFinancialMetric sales, DashboardFinancialMetric prizes, DashboardFinancialMetric refunds,
            String grossGamingRevenue) { }
    private record WalletBalances(BigDecimal transferable, BigDecimal promotional) { }

    @Transactional(readOnly = true)
    public Page<FinancialLedgerJournalSummary> searchJournals(String query, String currency, String accountCode,
            Pageable pageable) {
        PageRequest page = boundedPage(pageable);
        String search = query == null || query.isBlank() ? null : "%" + query.trim() + "%";
        MapSqlParameterSource parameters = new MapSqlParameterSource()
                .addValue("query", search)
                .addValue("currency", normalizeCurrency(currency, true))
                .addValue("accountCode", blankToNull(accountCode))
                .addValue("limit", page.getPageSize())
                .addValue("offset", page.getOffset());
        String where = """
                where (:currency is null or j.currency=:currency)
                  and (:accountCode is null or exists (
                      select 1 from financial_ledger_journal_lines filter_line
                      where filter_line.journal_id=j.id and filter_line.account_code=:accountCode))
                  and (:query is null or j.source_type like :query or j.source_id like :query
                      or j.event_type like :query or j.operation_id like :query
                      or j.posting_reference like :query or j.description like :query)
                """;
        Long total = jdbc.queryForObject("""
                select count(*) from financial_ledger_journals j
                """ + where, parameters, Long.class);
        List<FinancialLedgerJournalSummary> rows = jdbc.query("""
                select j.id, j.source_type, j.source_id, j.event_type, j.operation_id,
                       j.posting_reference, j.currency, j.description, j.synthetic,
                       j.actor_user_id, j.reversal_of_journal_id, j.posted_at,
                       coalesce(sum(l.debit_amount), 0.00) as total_debits,
                       coalesce(sum(l.credit_amount), 0.00) as total_credits
                from financial_ledger_journals j
                left join financial_ledger_journal_lines l on l.journal_id=j.id
                """ + where + """
                group by j.id, j.source_type, j.source_id, j.event_type, j.operation_id,
                         j.posting_reference, j.currency, j.description, j.synthetic,
                         j.actor_user_id, j.reversal_of_journal_id, j.posted_at
                order by j.posted_at desc, j.id desc
                limit :limit offset :offset
                """, parameters, (result, rowNumber) -> new FinancialLedgerJournalSummary(
                result.getLong("id"), result.getString("source_type"), result.getString("source_id"),
                result.getString("event_type"), result.getString("operation_id"),
                result.getString("posting_reference"), result.getString("currency"),
                result.getString("description"), result.getBoolean("synthetic"),
                nullableLong(result, "actor_user_id"), nullableLong(result, "reversal_of_journal_id"),
                result.getTimestamp("posted_at").toInstant(), result.getBigDecimal("total_debits"),
                result.getBigDecimal("total_credits")));
        return new PageImpl<>(rows, page, total == null ? 0 : total);
    }

    @Transactional(readOnly = true)
    public FinancialLedgerJournalDetailResponse journalDetail(Long journalId) {
        FinancialLedgerJournalSummary journal = jdbc.query("""
                select j.id, j.source_type, j.source_id, j.event_type, j.operation_id,
                       j.posting_reference, j.currency, j.description, j.synthetic,
                       j.actor_user_id, j.reversal_of_journal_id, j.posted_at,
                       coalesce(sum(l.debit_amount), 0.00) as total_debits,
                       coalesce(sum(l.credit_amount), 0.00) as total_credits
                from financial_ledger_journals j
                left join financial_ledger_journal_lines l on l.journal_id=j.id
                where j.id=:id
                group by j.id, j.source_type, j.source_id, j.event_type, j.operation_id,
                         j.posting_reference, j.currency, j.description, j.synthetic,
                         j.actor_user_id, j.reversal_of_journal_id, j.posted_at
                """, new MapSqlParameterSource("id", journalId),
                (result, rowNumber) -> new FinancialLedgerJournalSummary(
                        result.getLong("id"), result.getString("source_type"), result.getString("source_id"),
                        result.getString("event_type"), result.getString("operation_id"),
                        result.getString("posting_reference"), result.getString("currency"),
                        result.getString("description"), result.getBoolean("synthetic"),
                        nullableLong(result, "actor_user_id"), nullableLong(result, "reversal_of_journal_id"),
                        result.getTimestamp("posted_at").toInstant(), result.getBigDecimal("total_debits"),
                        result.getBigDecimal("total_credits")))
                .stream().findFirst()
                .orElseThrow(() -> new NotFoundException("LEDGER_JOURNAL_NOT_FOUND", "Financial journal not found"));
        List<FinancialLedgerJournalLineResponse> lines = jdbc.query("""
                select l.line_number, l.account_code, a.account_name, l.wallet_owner_id,
                       l.debit_amount, l.credit_amount, l.currency
                from financial_ledger_journal_lines l
                join financial_ledger_accounts a on a.account_code=l.account_code
                where l.journal_id=:id
                order by l.line_number
                """, new MapSqlParameterSource("id", journalId), (result, rowNumber) ->
                new FinancialLedgerJournalLineResponse(
                        result.getInt("line_number"), result.getString("account_code"),
                        result.getString("account_name"), nullableLong(result, "wallet_owner_id"),
                        result.getBigDecimal("debit_amount"), result.getBigDecimal("credit_amount"),
                        result.getString("currency")));
        return new FinancialLedgerJournalDetailResponse(journal, lines);
    }

    @Transactional(readOnly = true)
    public FinancialLedgerTrialBalanceResponse trialBalance(String currency) {
        return trialBalance(currency, false, null, "UTC");
    }

    @Transactional(readOnly = true)
    public FinancialLedgerTrialBalanceResponse trialBalance(String currency, boolean syntheticOnly,
            String asOf, String timezone) {
        String normalizedCurrency = normalizeCurrency(currency, false);
        ZoneId zone;
        LocalDateTime localCutoff = null;
        try {
            zone = ZoneId.of(timezone == null || timezone.isBlank() ? "UTC" : timezone.trim());
            if (asOf != null && !asOf.isBlank()) localCutoff = LocalDateTime.parse(asOf.trim());
        } catch (java.time.DateTimeException exception) {
            throw new BadRequestException("LEDGER_CUTOFF_INVALID",
                    "As-of cutoff must be a local timestamp and timezone must be a valid IANA zone");
        }
        Timestamp cutoff = localCutoff == null ? null : Timestamp.from(localCutoff.atZone(zone).toInstant());
        List<FinancialLedgerTrialBalanceItem> accounts = jdbc.query("""
                select a.account_code, a.account_name, a.account_type, a.normal_balance,
                       :currency as currency,
                       coalesce(sum(case when j.id is not null then l.debit_amount else 0 end), 0.00) as total_debits,
                       coalesce(sum(case when j.id is not null then l.credit_amount else 0 end), 0.00) as total_credits
                from financial_ledger_accounts a
                left join financial_ledger_journal_lines l on l.account_code=a.account_code and l.currency=:currency
                left join financial_ledger_journals j on j.id=l.journal_id
                  and j.synthetic=:syntheticOnly and (:asOf is null or j.posted_at<=:asOf)
                where a.active=true or j.id is not null
                group by a.account_code, a.account_name, a.account_type, a.normal_balance
                order by a.account_code
                """,
                new MapSqlParameterSource().addValue("currency", normalizedCurrency)
                        .addValue("syntheticOnly", syntheticOnly).addValue("asOf", cutoff),
                (result, rowNumber) -> {
                    BigDecimal debits = result.getBigDecimal("total_debits");
                    BigDecimal credits = result.getBigDecimal("total_credits");
                    BigDecimal balance = "DEBIT".equals(result.getString("normal_balance"))
                            ? debits.subtract(credits) : credits.subtract(debits);
                    return new FinancialLedgerTrialBalanceItem(
                            result.getString("account_code"), result.getString("account_name"),
                            result.getString("account_type"), result.getString("normal_balance"),
                            result.getString("currency"), debits, credits, balance);
                });
        BigDecimal totalDebits = accounts.stream().map(FinancialLedgerTrialBalanceItem::totalDebits)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal totalCredits = accounts.stream().map(FinancialLedgerTrialBalanceItem::totalCredits)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        return new FinancialLedgerTrialBalanceResponse(normalizedCurrency, syntheticOnly,
                cutoff == null ? null : cutoff.toInstant(), zone.getId(), totalDebits, totalCredits,
                totalDebits.subtract(totalCredits), accounts);
    }

    @Transactional(readOnly = true)
    public Page<WalletLedgerReconciliationItem> reconcileWallets(String currency, Pageable pageable) {
        PageRequest page = boundedPage(pageable);
        String normalizedCurrency = normalizeCurrency(currency, true);
        MapSqlParameterSource parameters = new MapSqlParameterSource()
                .addValue("currency", normalizedCurrency)
                .addValue("limit", page.getPageSize())
                .addValue("offset", page.getOffset());
        Long total = jdbc.queryForObject(WALLET_RECONCILIATION_CTES + """
                select count(*) from reconciliation_keys
                """, parameters, Long.class);
        List<WalletLedgerReconciliationItem> rows = jdbc.query(WALLET_RECONCILIATION_CTES + """
                select k.owner_id, coalesce(u.display_name, concat('[missing user #', k.owner_id, ']')) as display_name,
                       k.currency, w.owner_id is not null as wallet_exists,
                       coalesce(l.ledger_line_count, 0)>0 as ledger_entries_exist,
                       coalesce(w.available_balance, 0.00) as wallet_transferable,
                       coalesce(l.transferable, 0.00) as ledger_transferable,
                       coalesce(w.promotional_balance, 0.00) as wallet_promotional,
                       coalesce(l.promotional, 0.00) as ledger_promotional
                from reconciliation_keys k
                left join wallet_balances w on w.owner_id=k.owner_id and w.currency=k.currency
                left join ledger_balances l on l.owner_id=k.owner_id and l.currency=k.currency
                left join users u on u.id=k.owner_id
                order by k.owner_id, k.currency
                limit :limit offset :offset
                """, parameters, (result, rowNumber) -> {
                    BigDecimal walletTransferable = result.getBigDecimal("wallet_transferable");
                    BigDecimal ledgerTransferable = result.getBigDecimal("ledger_transferable");
                    BigDecimal walletPromotional = result.getBigDecimal("wallet_promotional");
                    BigDecimal ledgerPromotional = result.getBigDecimal("ledger_promotional");
                    return new WalletLedgerReconciliationItem(
                            result.getLong("owner_id"), result.getString("display_name"), result.getString("currency"),
                            result.getBoolean("wallet_exists"), result.getBoolean("ledger_entries_exist"),
                            walletTransferable, ledgerTransferable, walletTransferable.subtract(ledgerTransferable),
                            walletPromotional, ledgerPromotional, walletPromotional.subtract(ledgerPromotional));
                });
        return new PageImpl<>(rows, page, total == null ? 0 : total);
    }

    @Transactional(readOnly = true)
    public long walletReconciliationExceptionCount() {
        Long count = jdbc.queryForObject(WALLET_RECONCILIATION_CTES + """
                select count(*)
                from reconciliation_keys k
                left join wallets w on w.owner_id=k.owner_id and w.currency=k.currency
                left join ledger_balances l on l.owner_id=k.owner_id and l.currency=k.currency
                where w.owner_id is null
                   or coalesce(w.available_balance, 0.00) <> coalesce(l.transferable, 0.00)
                   or coalesce(w.promotional_balance, 0.00) <> coalesce(l.promotional, 0.00)
                """, new MapSqlParameterSource().addValue("currency", null, java.sql.Types.VARCHAR), Long.class);
        return count == null ? 0 : count;
    }

    /** Reports posted journal headers that have no lines or whose debit and credit totals differ. */
    @Transactional(readOnly = true)
    public Page<FinancialLedgerIntegrityItem> unbalancedJournals(String currency, Pageable pageable) {
        return unbalancedJournals(currency, false, pageable);
    }

    @Transactional(readOnly = true)
    public Page<FinancialLedgerIntegrityItem> unbalancedJournals(String currency, boolean syntheticOnly,
            Pageable pageable) {
        PageRequest page = boundedPage(pageable);
        String normalizedCurrency = normalizeCurrency(currency, true);
        MapSqlParameterSource parameters = new MapSqlParameterSource()
                .addValue("currency", normalizedCurrency)
                .addValue("syntheticOnly", syntheticOnly)
                .addValue("limit", page.getPageSize())
                .addValue("offset", page.getOffset());
        String exceptions = """
                from financial_ledger_journals j
                left join financial_ledger_journal_lines l on l.journal_id=j.id
                where (:currency is null or j.currency=:currency)
                  and j.synthetic=:syntheticOnly
                group by j.id, j.source_type, j.source_id, j.event_type, j.operation_id,
                         j.posting_reference, j.currency, j.description, j.synthetic, j.posted_at
                having count(l.id)=0 or coalesce(sum(l.debit_amount),0)<>coalesce(sum(l.credit_amount),0)
                """;
        Long total = jdbc.queryForObject("select count(*) from (select j.id " + exceptions + ") exceptions",
                parameters, Long.class);
        List<FinancialLedgerIntegrityItem> rows = jdbc.query("""
                select j.id, j.source_type, j.source_id, j.event_type, j.operation_id,
                       j.currency, j.synthetic, j.posted_at,
                       count(l.id) as line_count,
                       coalesce(sum(l.debit_amount),0.00) as total_debits,
                       coalesce(sum(l.credit_amount),0.00) as total_credits,
                       case when count(l.id)=0 then 'MISSING_LINES' else 'DEBITS_DO_NOT_EQUAL_CREDITS' end as exception_reason
                """ + exceptions + """
                order by j.posted_at desc, j.id desc
                limit :limit offset :offset
                """, parameters, (result, rowNumber) -> new FinancialLedgerIntegrityItem(
                result.getLong("id"), result.getString("source_type"), result.getString("source_id"),
                result.getString("event_type"), result.getString("operation_id"),
                result.getString("currency"), result.getBoolean("synthetic"),
                result.getTimestamp("posted_at").toInstant(), result.getInt("line_count"),
                result.getBigDecimal("total_debits"), result.getBigDecimal("total_credits"),
                result.getBigDecimal("total_debits").subtract(result.getBigDecimal("total_credits")),
                result.getString("exception_reason")));
        return new PageImpl<>(rows, page, total == null ? 0 : total);
    }

    private PageRequest boundedPage(Pageable pageable) {
        int page = Math.max(0, pageable.getPageNumber());
        int size = Math.max(1, Math.min(MAX_PAGE_SIZE, pageable.getPageSize()));
        return PageRequest.of(page, size);
    }

    private String normalizeCurrency(String currency, boolean optional) {
        if (currency == null || currency.isBlank()) {
            if (optional) return null;
            throw new BadRequestException("LEDGER_CURRENCY_REQUIRED", "A three-letter currency is required");
        }
        String normalized = currency.trim().toUpperCase(java.util.Locale.ROOT);
        if (!normalized.matches("[A-Z]{3}")) {
            throw new BadRequestException("LEDGER_CURRENCY_INVALID", "Currency must be a three-letter code");
        }
        return normalized;
    }

    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static Long nullableLong(java.sql.ResultSet result, String column) throws java.sql.SQLException {
        long value = result.getLong(column);
        return result.wasNull() ? null : value;
    }
}
