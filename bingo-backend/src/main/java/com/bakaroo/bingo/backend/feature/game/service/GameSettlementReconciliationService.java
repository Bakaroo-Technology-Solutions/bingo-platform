package com.bakaroo.bingo.backend.feature.game.service;

import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class GameSettlementReconciliationService {
    public record Result(boolean reconciled, Map<String, Long> exceptions) {
    }

    private final JdbcTemplate jdbc;

    public GameSettlementReconciliationService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional(readOnly = true)
    public Result inspect(Long sessionId) {
        Map<String, Long> exceptions = new LinkedHashMap<>();
        addIfPresent(exceptions, "MISSING_TICKET_JOURNAL", count("""
                select count(*)
                from bingo_tickets t
                left join financial_ledger_journals j
                  on j.source_type = 'BINGO_TICKET' and j.source_id = cast(t.id as char)
                 and j.event_type = 'TICKET_SALE'
                where t.session_id = ? and j.id is null
                """, sessionId));
        addIfPresent(exceptions, "MISSING_TICKET_WALLET_TRANSACTION", count("""
                select count(*) from (
                    select t.id
                    from bingo_tickets t
                    join bingo_sessions s on s.id = t.session_id
                    left join wallet_transactions w
                      on w.reference_type = 'BINGO_TICKET' and w.reference_id = t.id
                     and w.transaction_type = 'TICKET_PURCHASE_DEBIT'
                    left join wallets wa on wa.id = w.wallet_id
                    where t.session_id = ?
                    group by t.id
                    having count(w.id) <> 1
                        or max(w.amount) <> max(s.ticket_price_snapshot)
                        or max(wa.owner_id) <> max(t.owner_id)
                        or max(w.currency) <> max(s.currency_snapshot)
                ) missing_transactions
                """, sessionId));
        addIfPresent(exceptions, "MISSING_ENTITLEMENT_JOURNAL", count("""
                select count(*)
                from bingo_prize_entitlements p
                left join financial_ledger_journals created
                  on created.source_type = 'PRIZE_ENTITLEMENT'
                 and created.source_id = cast(p.id as char)
                 and created.event_type = 'PRIZE_ENTITLEMENT_CREATED'
                left join financial_ledger_journals payout
                  on payout.source_type = 'PRIZE_ENTITLEMENT'
                 and payout.source_id = cast(p.id as char)
                 and payout.event_type = 'PRIZE_WALLET_CREDIT'
                left join financial_ledger_journals suspense
                  on suspense.source_type = 'PRIZE_ENTITLEMENT'
                 and suspense.source_id = cast(p.id as char)
                 and suspense.event_type = 'PRIZE_ENTITLEMENT_SUSPENSE'
                where p.session_id = ?
                  and (created.id is null
                    or (p.status = 'SETTLED' and payout.id is null)
                    or (p.status = 'VOID' and suspense.id is null))
                """, sessionId));
        addIfPresent(exceptions, "MISMATCHED_PRIZE_JOURNAL_ACTOR", count("""
                select count(*)
                from bingo_prize_entitlements p
                join bingo_win_claims c on c.id = p.win_claim_id
                left join financial_ledger_journals created
                  on created.source_type = 'PRIZE_ENTITLEMENT'
                 and created.source_id = cast(p.id as char)
                 and created.event_type = 'PRIZE_ENTITLEMENT_CREATED'
                left join financial_ledger_journals payout
                  on payout.source_type = 'PRIZE_ENTITLEMENT'
                 and payout.source_id = cast(p.id as char)
                 and payout.event_type = 'PRIZE_WALLET_CREDIT'
                where p.session_id = ?
                  and ((created.id is not null
                        and (created.actor_user_id is null or c.reviewed_by_user_id is null
                            or created.actor_user_id <> c.reviewed_by_user_id))
                    or (p.status = 'SETTLED' and payout.id is not null
                        and (payout.actor_user_id is null or p.settled_by_user_id is null
                            or payout.actor_user_id <> p.settled_by_user_id)))
                """, sessionId));
        addIfPresent(exceptions, "MISSING_REJECTED_CLAIM_JOURNAL", count("""
                select count(*)
                from bingo_win_claims c
                left join financial_ledger_journals j
                  on j.source_type = 'WIN_CLAIM' and j.source_id = cast(c.id as char)
                 and j.event_type = 'VALID_CLAIM_REJECTED'
                where c.session_id = ? and c.status = 'REJECTED'
                  and c.server_validation_passed = true and j.id is null
                """, sessionId));
        addIfPresent(exceptions, "MISSING_PRIZE_WALLET_TRANSACTION", count("""
                select count(*) from (
                    select p.id
                    from bingo_prize_entitlements p
                    left join wallet_transactions w
                      on w.reference_type = 'BINGO_PRIZE' and w.reference_id = p.id
                     and w.transaction_type = 'PRIZE_CREDIT'
                    left join wallets wa on wa.id = w.wallet_id
                    where p.session_id = ? and p.status = 'SETTLED'
                    group by p.id
                    having count(w.id) <> 1 or max(w.amount) <> max(p.prize_amount)
                        or max(wa.owner_id) <> max(p.claimant_id)
                        or max(w.currency) <> max(p.currency)
                ) mismatched_prize_transactions
                """, sessionId));
        addIfPresent(exceptions, "FINANCIAL_JOURNAL_AMOUNT_MISMATCH", count("""
                select count(*)
                from (
                    select j.id
                    from bingo_tickets t
                    join bingo_sessions s on s.id = t.session_id
                    join financial_ledger_journals j
                      on j.source_type = 'BINGO_TICKET' and j.source_id = cast(t.id as char)
                     and j.event_type = 'TICKET_SALE'
                    left join financial_ledger_journal_lines l on l.journal_id = j.id
                    where t.session_id = ?
                    group by j.id, s.ticket_price_snapshot
                    having coalesce(sum(case when l.account_code = 'TICKET_SALES_REVENUE'
                        then l.credit_amount else 0 end), 0.00) <> s.ticket_price_snapshot
                        or coalesce(sum(case when l.account_code in
                            ('PLAYER_WALLET_LIABILITY', 'PLAYER_PROMOTIONAL_WALLET_LIABILITY')
                            then l.debit_amount else 0 end), 0.00) <> s.ticket_price_snapshot
                    union all
                    select j.id
                    from bingo_prize_entitlements p
                    join financial_ledger_journals j
                      on j.source_type = 'PRIZE_ENTITLEMENT' and j.source_id = cast(p.id as char)
                    left join financial_ledger_journal_lines l on l.journal_id = j.id
                    where p.session_id = ?
                    group by j.id, p.prize_amount, j.event_type, p.claimant_id
                    having (j.event_type = 'PRIZE_ENTITLEMENT_CREATED'
                        and (coalesce(sum(case when l.account_code = 'PRIZE_EXPENSE'
                                then l.debit_amount else 0 end), 0.00) <> p.prize_amount
                            or coalesce(sum(case when l.account_code = 'PRIZE_PAYABLE'
                                then l.credit_amount else 0 end), 0.00) <> p.prize_amount))
                        or (j.event_type = 'PRIZE_WALLET_CREDIT'
                        and (coalesce(sum(case when l.account_code = 'PRIZE_PAYABLE'
                                then l.debit_amount else 0 end), 0.00) <> p.prize_amount
                            or coalesce(sum(case when l.account_code = 'PLAYER_WALLET_LIABILITY'
                                and l.wallet_owner_id = p.claimant_id
                                then l.credit_amount else 0 end), 0.00) <> p.prize_amount))
                        or (j.event_type = 'PRIZE_ENTITLEMENT_SUSPENSE'
                        and (coalesce(sum(case when l.account_code = 'PRIZE_PAYABLE'
                                then l.debit_amount else 0 end), 0.00) <> p.prize_amount
                            or coalesce(sum(case when l.account_code = 'PRIZE_SUSPENSE'
                                then l.credit_amount else 0 end), 0.00) <> p.prize_amount))
                ) financial_mismatches
                """, sessionId, sessionId));
        addIfPresent(exceptions, "UNBALANCED_SESSION_JOURNAL", count("""
                with session_journals as (
                    select j.id
                    from bingo_tickets t
                    join financial_ledger_journals j
                      on j.source_type = 'BINGO_TICKET' and j.source_id = cast(t.id as char)
                     and j.event_type = 'TICKET_SALE'
                    where t.session_id = ?
                    union
                    select j.id
                    from bingo_prize_entitlements p
                    join financial_ledger_journals j
                      on j.source_type = 'PRIZE_ENTITLEMENT' and j.source_id = cast(p.id as char)
                    where p.session_id = ?
                    union
                    select j.id
                    from bingo_win_claims c
                    join financial_ledger_journals j
                      on j.source_type = 'WIN_CLAIM' and j.source_id = cast(c.id as char)
                     and j.event_type = 'VALID_CLAIM_REJECTED'
                    where c.session_id = ?
                )
                select count(*) from (
                    select j.id
                    from session_journals s
                    join financial_ledger_journals j on j.id = s.id
                    left join financial_ledger_journal_lines l on l.journal_id = j.id
                    group by j.id
                    having count(l.id) = 0 or sum(l.debit_amount) <> sum(l.credit_amount)
                ) unbalanced
                """, sessionId, sessionId, sessionId));
        addIfPresent(exceptions, "WALLET_LEDGER_DISCREPANCY", count("""
                with session_owners as (
                    select distinct t.owner_id as owner_id, s.currency_snapshot as currency
                    from bingo_tickets t join bingo_sessions s on s.id = t.session_id
                    where t.session_id = ?
                    union
                    select distinct p.claimant_id as owner_id, p.currency
                    from bingo_prize_entitlements p
                    where p.session_id = ?
                ),
                wallet_ledger as (
                    select l.wallet_owner_id as owner_id, j.currency,
                        sum(case when l.account_code = 'PLAYER_WALLET_LIABILITY'
                            then l.credit_amount - l.debit_amount else 0 end) as transferable,
                        sum(case when l.account_code = 'PLAYER_PROMOTIONAL_WALLET_LIABILITY'
                            then l.credit_amount - l.debit_amount else 0 end) as promotional
                    from financial_ledger_journals j
                    join financial_ledger_journal_lines l on l.journal_id = j.id
                    where l.wallet_owner_id is not null
                      and l.account_code in ('PLAYER_WALLET_LIABILITY', 'PLAYER_PROMOTIONAL_WALLET_LIABILITY')
                    group by l.wallet_owner_id, j.currency
                )
                select count(*)
                from session_owners o
                left join wallets w on w.owner_id = o.owner_id and w.currency = o.currency
                left join wallet_ledger l on l.owner_id = o.owner_id and l.currency = o.currency
                where w.id is null
                   or w.available_balance <> coalesce(l.transferable, 0.00)
                   or w.promotional_balance <> coalesce(l.promotional, 0.00)
                """, sessionId, sessionId));
        return new Result(exceptions.isEmpty(), Map.copyOf(exceptions));
    }

    private long count(String sql, Object... args) {
        Long result = jdbc.queryForObject(sql, Long.class, args);
        return result == null ? 0 : result;
    }

    private static void addIfPresent(Map<String, Long> exceptions, String code, long count) {
        if (count > 0) {
            exceptions.put(code, count);
        }
    }
}
