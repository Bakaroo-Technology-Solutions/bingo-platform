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
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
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

    private final NamedParameterJdbcTemplate jdbc;

    public FinancialLedgerQueryService(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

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
        Long total = jdbc.queryForObject("""
                select count(*) from wallets w
                where (:currency is null or w.currency=:currency)
                """, parameters, Long.class);
        List<WalletLedgerReconciliationItem> rows = jdbc.query("""
                select w.owner_id, u.display_name, w.currency,
                       w.available_balance as wallet_transferable,
                       coalesce(sum(case when l.account_code='PLAYER_WALLET_LIABILITY'
                           then l.credit_amount-l.debit_amount else 0 end), 0.00) as ledger_transferable,
                       w.promotional_balance as wallet_promotional,
                       coalesce(sum(case when l.account_code='PLAYER_PROMOTIONAL_WALLET_LIABILITY'
                           then l.credit_amount-l.debit_amount else 0 end), 0.00) as ledger_promotional
                from wallets w
                join users u on u.id=w.owner_id
                left join financial_ledger_journal_lines l
                  on l.wallet_owner_id=w.owner_id and l.currency=w.currency
                where (:currency is null or w.currency=:currency)
                group by w.owner_id, u.display_name, w.currency, w.available_balance, w.promotional_balance
                order by w.owner_id
                limit :limit offset :offset
                """, parameters, (result, rowNumber) -> {
                    BigDecimal walletTransferable = result.getBigDecimal("wallet_transferable");
                    BigDecimal ledgerTransferable = result.getBigDecimal("ledger_transferable");
                    BigDecimal walletPromotional = result.getBigDecimal("wallet_promotional");
                    BigDecimal ledgerPromotional = result.getBigDecimal("ledger_promotional");
                    return new WalletLedgerReconciliationItem(
                            result.getLong("owner_id"), result.getString("display_name"), result.getString("currency"),
                            walletTransferable, ledgerTransferable, walletTransferable.subtract(ledgerTransferable),
                            walletPromotional, ledgerPromotional, walletPromotional.subtract(ledgerPromotional));
                });
        return new PageImpl<>(rows, page, total == null ? 0 : total);
    }

    /** Reports posted journal headers that have no lines or whose debit and credit totals differ. */
    @Transactional(readOnly = true)
    public Page<FinancialLedgerIntegrityItem> unbalancedJournals(String currency, Pageable pageable) {
        PageRequest page = boundedPage(pageable);
        String normalizedCurrency = normalizeCurrency(currency, true);
        MapSqlParameterSource parameters = new MapSqlParameterSource()
                .addValue("currency", normalizedCurrency)
                .addValue("limit", page.getPageSize())
                .addValue("offset", page.getOffset());
        String exceptions = """
                from financial_ledger_journals j
                left join financial_ledger_journal_lines l on l.journal_id=j.id
                where (:currency is null or j.currency=:currency)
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
