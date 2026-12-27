package com.bakaroo.bingo.backend.feature.wallet.service;

import com.bakaroo.bingo.backend.common.exception.NotFoundException;
import com.bakaroo.bingo.backend.feature.audit.service.AuditLogService;
import com.bakaroo.bingo.backend.feature.user.entity.User;
import com.bakaroo.bingo.backend.feature.wallet.dto.PaymentGatewayDailyReconciliationResponse;
import com.bakaroo.bingo.backend.feature.wallet.dto.PaymentGatewayDailyReconciliationResponse.Category;
import com.bakaroo.bingo.backend.feature.wallet.dto.PaymentGatewayDailyReconciliationResponse.Finding;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.beans.factory.annotation.Value;

@Service
public class PaymentGatewayFinancialReconciliationService {
    private final JdbcTemplate jdbc;
    private final AuditLogService audit;
    private final String businessTimezone;
    private final ZoneId businessZone;

    public PaymentGatewayFinancialReconciliationService(JdbcTemplate jdbc, AuditLogService audit,
            @Value("${app.business-timezone:Africa/Addis_Ababa}") String businessTimezone) {
        this.jdbc = jdbc;
        this.audit = audit;
        this.businessZone = ZoneId.of(businessTimezone);
        this.businessTimezone = businessZone.getId();
    }

    @Transactional
    public PaymentGatewayDailyReconciliationResponse reconcile(LocalDate businessDate, User actor) {
        Instant start = businessDate.atStartOfDay(businessZone).toInstant();
        Instant end = businessDate.plusDays(1).atStartOfDay(businessZone).toInstant();
        Timestamp from = Timestamp.from(start);
        Timestamp until = Timestamp.from(end);

        ProviderCoverage providerCoverage = providerCoverage(start, end);
        CountAmount provider = aggregate("""
                select count(*) as record_count, coalesce(sum(amount), 0.00) as amount
                from (
                    select i.receiving_bank_account_id, r.normalized_transaction_reference,
                           r.event_kind, r.transaction_direction, max(r.amount) as amount
                    from payment_gateway_provider_report_rows r
                    join payment_gateway_provider_report_imports i on i.id=r.import_id
                    join deposit_receiving_bank_accounts a on a.id=i.receiving_bank_account_id
                    where r.event_kind='PAYMENT' and r.transaction_direction='INCOMING'
                      and r.currency='ETB' and r.provider_transaction_at>=? and r.provider_transaction_at<?
                      and i.coverage_start<=r.provider_transaction_at
                      and i.coverage_end>r.provider_transaction_at
                      and not exists (
                          select 1 from payment_gateway_provider_report_imports newer
                          where newer.receiving_bank_account_id=i.receiving_bank_account_id
                            and newer.coverage_start<=r.provider_transaction_at
                            and newer.coverage_end>r.provider_transaction_at
                            and (newer.imported_at>i.imported_at
                                 or (newer.imported_at=i.imported_at and newer.id>i.id))
                      )
                    group by i.receiving_bank_account_id, r.normalized_transaction_reference,
                             r.event_kind, r.transaction_direction
                    having count(distinct r.amount, r.currency, r.provider_transaction_at)=1
                ) official_transactions
                """, from, until);
        CountAmount events = aggregate("""
                select count(*) as record_count, coalesce(sum(amount), 0.00) as amount
                from payment_gateway_events
                where payment_provider='TELEBIRR' and event_kind='PAYMENT'
                  and transaction_direction='INCOMING' and ingestion_status='ACCEPTED'
                  and currency='ETB' and provider_transaction_at>=? and provider_transaction_at<?
                """, from, until);
        CountAmount matches = aggregate("""
                select count(distinct m.payment_event_id) as record_count,
                       coalesce(sum(e.amount), 0.00) as amount
                from deposit_payment_matches m
                join payment_gateway_events e on e.id=m.payment_event_id
                where m.matching_result in ('EXACT','MANUAL_LINK')
                  and e.provider_transaction_at>=? and e.provider_transaction_at<?
                """, from, until);
        CountAmount verified = aggregate("""
                select count(distinct v.deposit_claim_id) as record_count,
                       coalesce(sum(d.submitted_cash_amount), 0.00) as amount
                from deposit_verification_attempts v
                join deposit_claims d on d.id=v.deposit_claim_id
                where v.outcome='MATCHED'
                  and coalesce(v.verified_at,v.created_at)>=? and coalesce(v.verified_at,v.created_at)<?
                """, from, until);
        CountAmount walletCredits = aggregate("""
                select count(*) as record_count, coalesce(sum(amount), 0.00) as amount
                from wallet_transactions
                where reference_type='DEPOSIT_CLAIM' and transaction_type='DEPOSIT_CREDIT'
                  and created_at>=? and created_at<?
                """, from, until);
        CountAmount ledger = aggregate("""
                select count(distinct j.id) as record_count,
                       coalesce(sum(l.credit_amount), 0.00) as amount
                from financial_ledger_journals j
                join financial_ledger_journal_lines l on l.journal_id=j.id
                where j.source_type='DEPOSIT_CLAIM' and j.event_type='DEPOSIT_CREDIT'
                  and l.account_code='PLAYER_WALLET_LIABILITY'
                  and j.posted_at>=? and j.posted_at<?
                """, from, until);
        CountAmount eventExceptions = aggregate("""
                select count(*) as record_count, coalesce(sum(e.amount), 0.00) as amount
                from payment_gateway_exceptions x
                join payment_gateway_events e on e.id=x.payment_event_id
                where x.status='OPEN' and x.created_at<?
                """, until);
        CountAmount claimConflicts = aggregate("""
                select count(*) as record_count, coalesce(sum(contested_amount), 0.00) as amount
                from deposit_payment_claim_conflicts
                where status='OPEN' and created_at<?
                """, until);
        long openExceptions = eventExceptions.count() + claimConflicts.count();

        List<Finding> findings = new ArrayList<>();
        if (providerCoverage.incompleteAccounts() > 0) {
            findings.add(new Finding("PROVIDER_STATEMENT_COVERAGE_GAP",
                    providerCoverage.incompleteAccounts(), BigDecimal.ZERO));
        }
        add(findings, "DUPLICATE_PROVIDER_ROWS", aggregate("""
                select count(*) as record_count, coalesce(sum(amount), 0.00) as amount
                from (
                    select min(r.amount) as amount
                    from payment_gateway_provider_report_rows r
                    join payment_gateway_provider_report_imports i on i.id=r.import_id
                    where r.provider_transaction_at>=? and r.provider_transaction_at<?
                      and not exists (
                          select 1 from payment_gateway_provider_report_imports newer
                          where newer.receiving_bank_account_id=i.receiving_bank_account_id
                            and newer.coverage_start<=r.provider_transaction_at
                            and newer.coverage_end>r.provider_transaction_at
                            and (newer.imported_at>i.imported_at
                                 or (newer.imported_at=i.imported_at and newer.id>i.id))
                      )
                    group by i.receiving_bank_account_id, r.normalized_transaction_reference,
                             r.event_kind, r.transaction_direction, r.amount, r.currency,
                             r.provider_transaction_at
                    having count(*)>1
                ) duplicate_rows
                """, from, until));
        add(findings, "CONFLICTING_PROVIDER_RECORDS", aggregate("""
                select count(*) as record_count, 0.00 as amount
                from (
                    select i.receiving_bank_account_id, r.normalized_transaction_reference,
                           r.event_kind, r.transaction_direction
                    from payment_gateway_provider_report_rows r
                    join payment_gateway_provider_report_imports i on i.id=r.import_id
                    where r.provider_transaction_at>=? and r.provider_transaction_at<?
                      and not exists (
                          select 1 from payment_gateway_provider_report_imports newer
                          where newer.receiving_bank_account_id=i.receiving_bank_account_id
                            and newer.coverage_start<=r.provider_transaction_at
                            and newer.coverage_end>r.provider_transaction_at
                            and (newer.imported_at>i.imported_at
                                 or (newer.imported_at=i.imported_at and newer.id>i.id))
                      )
                    group by i.receiving_bank_account_id, r.normalized_transaction_reference,
                             r.event_kind, r.transaction_direction
                    having count(distinct r.amount, r.currency, r.provider_transaction_at)>1
                ) conflicting_rows
                """, from, until));
        add(findings, "OFFICIAL_PAYMENT_WITHOUT_GATEWAY_EVENT", aggregate("""
                select count(*) as record_count, coalesce(sum(r.amount), 0.00) as amount
                from payment_gateway_provider_report_rows r
                join payment_gateway_provider_report_imports i on i.id=r.import_id
                join deposit_receiving_bank_accounts a on a.id=i.receiving_bank_account_id
                where r.event_kind='PAYMENT' and r.transaction_direction='INCOMING'
                  and r.provider_transaction_at>=? and r.provider_transaction_at<?
                  and i.coverage_start<=r.provider_transaction_at
                  and i.coverage_end>r.provider_transaction_at
                  and not exists (
                      select 1 from payment_gateway_events e
                      where e.payment_provider='TELEBIRR'
                        and e.receiving_bank_account_id=i.receiving_bank_account_id
                        and e.normalized_transaction_reference=r.normalized_transaction_reference
                        and e.event_kind=r.event_kind and e.transaction_direction=r.transaction_direction
                        and e.provider_transaction_at>=? and e.provider_transaction_at<?
                  )
                  and not exists (
                      select 1 from payment_gateway_provider_report_imports newer
                      where newer.receiving_bank_account_id=i.receiving_bank_account_id
                        and newer.coverage_start<=r.provider_transaction_at
                        and newer.coverage_end>r.provider_transaction_at
                        and (newer.imported_at>i.imported_at
                             or (newer.imported_at=i.imported_at and newer.id>i.id))
                  )
                """, from, until, from, until));
        add(findings, "OFFICIAL_PAYMENT_WITHOUT_DEPOSIT_REQUEST", aggregate("""
                select count(*) as record_count, coalesce(sum(r.amount), 0.00) as amount
                from payment_gateway_provider_report_rows r
                join payment_gateway_provider_report_imports i on i.id=r.import_id
                join deposit_receiving_bank_accounts a on a.id=i.receiving_bank_account_id
                where r.event_kind='PAYMENT' and r.transaction_direction='INCOMING'
                  and r.provider_transaction_at>=? and r.provider_transaction_at<?
                  and not exists (
                      select 1 from deposit_claims d
                      where d.payment_provider=a.payment_provider_code
                        and d.normalized_payment_reference=r.normalized_transaction_reference
                        and d.receiving_bank_account_id=i.receiving_bank_account_id
                  )
                  and not exists (
                      select 1 from payment_gateway_provider_report_imports newer
                      where newer.receiving_bank_account_id=i.receiving_bank_account_id
                        and newer.coverage_start<=r.provider_transaction_at
                        and newer.coverage_end>r.provider_transaction_at
                        and (newer.imported_at>i.imported_at
                             or (newer.imported_at=i.imported_at and newer.id>i.id))
                  )
                """, from, until));
        add(findings, "GATEWAY_PAYMENT_WITHOUT_OFFICIAL_PROVIDER_EVIDENCE", aggregate("""
                select count(*) as record_count, coalesce(sum(e.amount), 0.00) as amount
                from payment_gateway_events e
                join deposit_receiving_bank_accounts a on a.id=e.receiving_bank_account_id
                where e.payment_provider=a.payment_provider_code and e.event_kind='PAYMENT'
                  and e.transaction_direction='INCOMING' and e.ingestion_status='ACCEPTED'
                  and e.provider_transaction_at>=? and e.provider_transaction_at<?
                  and exists (
                      select 1 from payment_gateway_provider_report_imports i
                      where i.receiving_bank_account_id=e.receiving_bank_account_id
                        and i.coverage_start<=e.provider_transaction_at
                        and i.coverage_end>e.provider_transaction_at
                  )
                  and not exists (
                      select 1 from payment_gateway_provider_report_rows r
                      join payment_gateway_provider_report_imports i on i.id=r.import_id
                      where i.receiving_bank_account_id=e.receiving_bank_account_id
                        and r.normalized_transaction_reference=e.normalized_transaction_reference
                        and r.event_kind=e.event_kind and r.transaction_direction=e.transaction_direction
                        and r.amount=e.amount and r.currency=e.currency
                        and r.provider_transaction_at>=? and r.provider_transaction_at<?
                        and not exists (
                            select 1 from payment_gateway_provider_report_imports newer
                            where newer.receiving_bank_account_id=i.receiving_bank_account_id
                              and newer.coverage_start<=r.provider_transaction_at
                              and newer.coverage_end>r.provider_transaction_at
                              and (newer.imported_at>i.imported_at
                                   or (newer.imported_at=i.imported_at and newer.id>i.id))
                        )
                  )
                """, from, until, from, until));
        add(findings, "PROVIDER_EVENT_AMOUNT_OR_CURRENCY_MISMATCH", aggregate("""
                select count(*) as record_count, coalesce(sum(abs(r.amount-e.amount)), 0.00) as amount
                from payment_gateway_provider_report_rows r
                join payment_gateway_provider_report_imports i on i.id=r.import_id
                join deposit_receiving_bank_accounts a on a.id=i.receiving_bank_account_id
                join payment_gateway_events e
                  on e.payment_provider=a.payment_provider_code
                 and e.receiving_bank_account_id=i.receiving_bank_account_id
                 and e.normalized_transaction_reference=r.normalized_transaction_reference
                 and e.event_kind=r.event_kind and e.transaction_direction=r.transaction_direction
                 and e.provider_transaction_at>=? and e.provider_transaction_at<?
                where r.provider_transaction_at>=? and r.provider_transaction_at<?
                  and (r.amount<>e.amount or r.currency<>e.currency)
                  and i.coverage_start<=r.provider_transaction_at
                  and i.coverage_end>r.provider_transaction_at
                  and not exists (
                      select 1 from payment_gateway_provider_report_imports newer
                      where newer.receiving_bank_account_id=i.receiving_bank_account_id
                        and newer.coverage_start<=r.provider_transaction_at
                        and newer.coverage_end>r.provider_transaction_at
                        and (newer.imported_at>i.imported_at
                             or (newer.imported_at=i.imported_at and newer.id>i.id))
                  )
                """, from, until, from, until));
        add(findings, "RECEIVED_PAYMENT_WITHOUT_DEPOSIT_REQUEST", aggregate("""
                select count(*) as record_count, coalesce(sum(e.amount), 0.00) as amount
                from payment_gateway_events e
                join deposit_receiving_bank_accounts a on a.id=e.receiving_bank_account_id
                where e.payment_provider=a.payment_provider_code and e.event_kind='PAYMENT'
                  and e.transaction_direction='INCOMING' and e.ingestion_status='ACCEPTED'
                  and e.provider_transaction_at>=? and e.provider_transaction_at<?
                  and not exists (
                      select 1 from deposit_claims d
                      where d.payment_provider=e.payment_provider
                        and d.normalized_payment_reference=e.normalized_transaction_reference
                        and d.receiving_bank_account_id=e.receiving_bank_account_id
                  )
                """, from, until));
        add(findings, "OFFICIAL_REVERSAL_WITHOUT_GATEWAY_EVENT", aggregate("""
                select count(*) as record_count, coalesce(sum(r.amount), 0.00) as amount
                from payment_gateway_provider_report_rows r
                join payment_gateway_provider_report_imports i on i.id=r.import_id
                join deposit_receiving_bank_accounts a on a.id=i.receiving_bank_account_id
                where r.event_kind='REVERSAL' and r.transaction_direction='OUTGOING'
                  and r.provider_transaction_at>=? and r.provider_transaction_at<?
                  and i.coverage_start<=r.provider_transaction_at
                  and i.coverage_end>r.provider_transaction_at
                  and not exists (
                      select 1 from payment_gateway_events e
                      where e.payment_provider=a.payment_provider_code
                        and e.receiving_bank_account_id=i.receiving_bank_account_id
                        and e.normalized_transaction_reference=r.normalized_transaction_reference
                        and e.event_kind=r.event_kind and e.transaction_direction=r.transaction_direction
                        and e.amount=r.amount and e.currency=r.currency
                        and e.provider_transaction_at>=? and e.provider_transaction_at<?
                        and e.ingestion_status='ACCEPTED'
                  )
                  and not exists (
                      select 1 from payment_gateway_provider_report_imports newer
                      where newer.receiving_bank_account_id=i.receiving_bank_account_id
                        and newer.coverage_start<=r.provider_transaction_at
                        and newer.coverage_end>r.provider_transaction_at
                        and (newer.imported_at>i.imported_at
                             or (newer.imported_at=i.imported_at and newer.id>i.id))
                  )
                """, from, until, from, until));
        add(findings, "GATEWAY_REVERSAL_WITHOUT_OFFICIAL_PROVIDER_EVIDENCE", aggregate("""
                select count(*) as record_count, coalesce(sum(e.amount), 0.00) as amount
                from payment_gateway_events e
                join deposit_receiving_bank_accounts a on a.id=e.receiving_bank_account_id
                where e.payment_provider=a.payment_provider_code and e.event_kind='REVERSAL'
                  and e.transaction_direction='OUTGOING' and e.ingestion_status='ACCEPTED'
                  and e.provider_transaction_at>=? and e.provider_transaction_at<?
                  and exists (
                      select 1 from payment_gateway_provider_report_imports i
                      where i.receiving_bank_account_id=e.receiving_bank_account_id
                        and i.coverage_start<=e.provider_transaction_at
                        and i.coverage_end>e.provider_transaction_at
                  )
                  and not exists (
                      select 1 from payment_gateway_provider_report_rows r
                      join payment_gateway_provider_report_imports i on i.id=r.import_id
                      where i.receiving_bank_account_id=e.receiving_bank_account_id
                        and r.normalized_transaction_reference=e.normalized_transaction_reference
                        and r.event_kind=e.event_kind and r.transaction_direction=e.transaction_direction
                        and r.amount=e.amount and r.currency=e.currency
                        and r.provider_transaction_at>=? and r.provider_transaction_at<?
                        and not exists (
                            select 1 from payment_gateway_provider_report_imports newer
                            where newer.receiving_bank_account_id=i.receiving_bank_account_id
                              and newer.coverage_start<=r.provider_transaction_at
                              and newer.coverage_end>r.provider_transaction_at
                              and (newer.imported_at>i.imported_at
                                   or (newer.imported_at=i.imported_at and newer.id>i.id))
                        )
                  )
                """, from, until, from, until));
        add(findings, "PENDING_DEPOSIT_WITHOUT_PAYMENT", aggregate("""
                select count(*) as record_count, coalesce(sum(d.submitted_cash_amount), 0.00) as amount
                from deposit_claims d
                where d.status='PENDING' and d.submitted_at<?
                  and not exists (
                      select 1 from payment_gateway_events e
                      where e.event_kind='PAYMENT'
                        and e.transaction_direction='INCOMING' and e.ingestion_status='ACCEPTED'
                        and e.payment_provider=d.payment_provider
                        and e.normalized_transaction_reference=d.normalized_payment_reference
                        and e.receiving_bank_account_id=d.receiving_bank_account_id
                        and e.amount=d.submitted_cash_amount and e.currency=d.currency
                  )
                """, until));
        add(findings, "VERIFIED_DEPOSIT_WITHOUT_WALLET_CREDIT", aggregate("""
                select count(*) as record_count, coalesce(sum(d.calculated_credit_amount), 0.00) as amount
                from deposit_claims d
                where d.status='APPROVED'
                  and exists (select 1 from deposit_verification_attempts v
                              where v.deposit_claim_id=d.id and v.outcome='MATCHED')
                  and not exists (select 1 from wallet_transactions w
                                  where w.reference_type='DEPOSIT_CLAIM' and w.reference_id=d.id
                                    and w.transaction_type='DEPOSIT_CREDIT')
                """));
        add(findings, "WALLET_CREDIT_WITHOUT_VERIFIED_DEPOSIT", aggregate("""
                select count(*) as record_count, coalesce(sum(w.amount), 0.00) as amount
                from wallet_transactions w
                left join deposit_claims d on d.id=w.reference_id
                where w.reference_type='DEPOSIT_CLAIM' and w.transaction_type='DEPOSIT_CREDIT'
                  and (d.id is null or d.status<>'APPROVED'
                       or not exists (select 1 from deposit_verification_attempts v
                                      where v.deposit_claim_id=d.id and v.outcome='MATCHED'))
                  and w.created_at>=? and w.created_at<?
                """, from, until));
        add(findings, "DUPLICATE_WALLET_CREDITS", aggregate("""
                select count(*) as record_count, coalesce(sum(duplicate_credits.amount), 0.00) as amount
                from (
                    select reference_id, sum(amount) as amount
                    from wallet_transactions
                    where reference_type='DEPOSIT_CLAIM' and transaction_type='DEPOSIT_CREDIT'
                    group by reference_id having count(*)>1
                ) duplicate_credits
                join deposit_claims d on d.id=duplicate_credits.reference_id
                where d.submitted_at<?
                """, until));
        add(findings, "DEPOSIT_LEDGER_WALLET_AMOUNT_MISMATCH", aggregate("""
                select count(*) as record_count,
                       coalesce(sum(abs(coalesce(w.credit_amount,0.00)-coalesce(l.credit_amount,0.00))),0.00) as amount
                from deposit_claims d
                left join (
                    select reference_id, sum(amount) as credit_amount
                    from wallet_transactions
                    where reference_type='DEPOSIT_CLAIM' and transaction_type='DEPOSIT_CREDIT'
                    group by reference_id
                ) w on w.reference_id=d.id
                left join (
                    select j.source_id, sum(line.credit_amount) as credit_amount
                    from financial_ledger_journals j
                    join financial_ledger_journal_lines line on line.journal_id=j.id
                    where j.source_type='DEPOSIT_CLAIM' and j.event_type='DEPOSIT_CREDIT'
                      and line.account_code='PLAYER_WALLET_LIABILITY'
                    group by j.source_id
                ) l on l.source_id=cast(d.id as char)
                where d.status='APPROVED' and d.submitted_at<?
                  and coalesce(w.credit_amount,0.00)<>coalesce(l.credit_amount,0.00)
                """, until));
        add(findings, "DUPLICATE_DEPOSIT_LEDGER_ENTRIES", aggregate("""
                select count(*) as record_count, coalesce(sum(duplicate_entries.credit_amount),0.00) as amount
                from (
                    select source_id, sum(line.credit_amount) as credit_amount
                    from financial_ledger_journals j
                    join financial_ledger_journal_lines line on line.journal_id=j.id
                    where j.source_type='DEPOSIT_CLAIM' and j.event_type='DEPOSIT_CREDIT'
                      and line.account_code='PLAYER_WALLET_LIABILITY'
                    group by source_id having count(distinct j.id)>1
                ) duplicate_entries
                join deposit_claims d on cast(d.id as char)=duplicate_entries.source_id
                where d.submitted_at<?
                """, until));
        add(findings, "REVERSAL_REQUIRES_AUTHORIZED_RECONCILIATION", aggregate("""
                select count(distinct reversal.id) as record_count,
                       coalesce(sum(reversal.amount), 0.00) as amount
                from payment_gateway_events reversal
                join payment_gateway_events payment
                  on payment.payment_provider=reversal.payment_provider
                 and payment.receiving_bank_account_id=reversal.receiving_bank_account_id
                 and payment.normalized_transaction_reference=reversal.normalized_transaction_reference
                 and payment.event_kind='PAYMENT'
                join deposit_payment_matches m on m.payment_event_id=payment.id
                join deposit_claims d on d.id=m.deposit_claim_id and d.status='APPROVED'
                where reversal.event_kind='REVERSAL'
                  and reversal.provider_transaction_at>=? and reversal.provider_transaction_at<?
                """, from, until));
        add(findings, "OPEN_PAYMENT_EXCEPTIONS",
                new CountAmount(openExceptions, eventExceptions.amount().add(claimConflicts.amount())));

        boolean hasDiscrepancies = findings.stream().anyMatch(finding -> finding.recordCount() > 0);
        List<Category> categories = new ArrayList<>();
        categories.add(category("RECEIVED_PAYMENTS", events));
        categories.add(category("MATCHED_PAYMENTS", matches));
        categories.add(category("VERIFIED_PAYMENTS", verified));
        categories.add(category("COMPLETED_DEPOSITS", walletCredits));
        categories.add(category("UNMATCHED_PAYMENTS", aggregate("""
                select count(*) as record_count, coalesce(sum(amount),0.00) as amount
                from payment_gateway_events
                where payment_provider='TELEBIRR' and event_kind='PAYMENT'
                  and transaction_direction='INCOMING' and ingestion_status='ACCEPTED'
                  and matching_status='UNMATCHED' and provider_transaction_at>=?
                  and provider_transaction_at<?
                """, from, until)));
        categories.add(category("PENDING_VERIFICATION", aggregate("""
                select count(distinct d.id) as record_count,
                       coalesce(sum(d.submitted_cash_amount),0.00) as amount
                from deposit_claims d
                where d.status='PENDING' and d.submitted_at>=? and d.submitted_at<?
                  and exists (select 1 from deposit_payment_match_selections m
                              where m.deposit_claim_id=d.id
                                and m.matching_result in ('EXACT','MANUAL_LINK'))
                  and not exists (select 1 from deposit_verification_attempts v
                                  where v.deposit_claim_id=d.id and v.outcome='MATCHED')
                """, from, until)));
        categories.add(category("EXCEPTIONS",
                new CountAmount(openExceptions, eventExceptions.amount().add(claimConflicts.amount()))));
        categories.add(category("REVERSALS", aggregate("""
                select count(*) as record_count, coalesce(sum(amount),0.00) as amount
                from payment_gateway_events
                where event_kind='REVERSAL' and provider_transaction_at>=? and provider_transaction_at<?
                """, from, until)));
        BigDecimal discrepancyAmount = findings.stream().map(Finding::amount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        categories.add(new Category("FINANCIAL_DISCREPANCIES", findings.stream()
                .filter(finding -> finding.recordCount() > 0).count(), discrepancyAmount));
        String status = !providerCoverage.anyCoverage() ? "NO_PROVIDER_COVERAGE"
                : !providerCoverage.complete() ? "INSUFFICIENT_PROVIDER_COVERAGE"
                        : hasDiscrepancies ? "DISCREPANCIES" : "RECONCILED";
        Instant generatedAt = Instant.now();
        jdbc.update("""
                insert into payment_gateway_daily_reconciliation_reports
                    (business_date, business_timezone, period_start_utc, period_end_utc,
                     status, provider_evidence_count, gateway_event_count,
                     matched_deposit_count, verified_deposit_count, wallet_credit_count,
                     ledger_entry_count, open_exception_count, provider_amount, gateway_amount,
                     verified_amount, wallet_credit_amount, ledger_amount, generated_at, generated_by_user_id)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                on duplicate key update period_start_utc=values(period_start_utc),
                    period_end_utc=values(period_end_utc), status=values(status),
                    provider_evidence_count=values(provider_evidence_count),
                    gateway_event_count=values(gateway_event_count),
                    matched_deposit_count=values(matched_deposit_count),
                    verified_deposit_count=values(verified_deposit_count),
                    wallet_credit_count=values(wallet_credit_count),
                    ledger_entry_count=values(ledger_entry_count),
                    open_exception_count=values(open_exception_count),
                    provider_amount=values(provider_amount), gateway_amount=values(gateway_amount),
                    verified_amount=values(verified_amount), wallet_credit_amount=values(wallet_credit_amount),
                    ledger_amount=values(ledger_amount), generated_at=values(generated_at),
                    generated_by_user_id=values(generated_by_user_id)
                """, java.sql.Date.valueOf(businessDate), businessTimezone,
                LocalDateTime.ofInstant(start, ZoneOffset.UTC), LocalDateTime.ofInstant(end, ZoneOffset.UTC),
                status, provider.count(), events.count(), matches.count(),
                verified.count(), walletCredits.count(), ledger.count(), openExceptions, provider.amount(),
                events.amount(), verified.amount(), walletCredits.amount(), ledger.amount(),
                Timestamp.from(generatedAt), actor == null ? null : actor.getId());
        Long reportId = jdbc.queryForObject("""
                select id from payment_gateway_daily_reconciliation_reports
                where business_date=? and business_timezone=?
                """, Long.class, java.sql.Date.valueOf(businessDate), businessTimezone);
        jdbc.update("delete from payment_gateway_daily_reconciliation_findings where report_id=?", reportId);
        for (Category category : categories) {
            jdbc.update("""
                    insert into payment_gateway_daily_reconciliation_findings
                        (report_id, finding_code, record_count, amount)
                    values (?, ?, ?, ?)
                    """, reportId, "CATEGORY_" + category.code(), category.recordCount(), category.amount());
        }
        for (Finding finding : findings) {
            if (finding.recordCount() > 0) {
                jdbc.update("""
                        insert into payment_gateway_daily_reconciliation_findings
                            (report_id, finding_code, record_count, amount)
                        values (?, ?, ?, ?)
                        """, reportId, finding.code(), finding.recordCount(), finding.amount());
            }
        }
        if (actor != null) {
            audit.record(actor, "PAYMENT_GATEWAY_FINANCIAL_RECONCILIATION_RUN",
                    "PAYMENT_GATEWAY_DAILY_REPORT", reportId, "Authorized reconciliation snapshot generated",
                    null, Map.of("businessDate", businessDate.toString(), "status", status,
                            "businessTimezone", businessTimezone,
                            "findingCount", findings.stream().filter(f -> f.recordCount() > 0).count()));
        }
        return new PaymentGatewayDailyReconciliationResponse(reportId, businessDate, businessTimezone, start, end,
                status, provider.count(), events.count(), matches.count(), verified.count(), walletCredits.count(), ledger.count(),
                openExceptions, provider.amount(), events.amount(), verified.amount(), walletCredits.amount(),
                ledger.amount(), generatedAt, categories, findings.stream().filter(f -> f.recordCount() > 0).toList());
    }

    @Transactional(readOnly = true)
    public PaymentGatewayDailyReconciliationResponse get(LocalDate businessDate) {
        return get(businessDate, businessTimezone);
    }

    @Transactional(readOnly = true)
    public PaymentGatewayDailyReconciliationResponse get(LocalDate businessDate, String requestedTimezone) {
        String timezone = ZoneId.of(requestedTimezone).getId();
        PaymentGatewayDailyReconciliationResponse report = jdbc.query("""
                select id, business_date, business_timezone, period_start_utc, period_end_utc,
                       status, provider_evidence_count, gateway_event_count,
                       matched_deposit_count, verified_deposit_count, wallet_credit_count,
                       ledger_entry_count, open_exception_count, provider_amount, gateway_amount,
                       verified_amount, wallet_credit_amount, ledger_amount, generated_at
                from payment_gateway_daily_reconciliation_reports
                where business_date=? and business_timezone=?
                """, result -> result.next() ? new PaymentGatewayDailyReconciliationResponse(
                result.getLong("id"), result.getDate("business_date").toLocalDate(),
                result.getString("business_timezone"),
                result.getObject("period_start_utc", LocalDateTime.class).toInstant(ZoneOffset.UTC),
                result.getObject("period_end_utc", LocalDateTime.class).toInstant(ZoneOffset.UTC),
                result.getString("status"),
                result.getLong("provider_evidence_count"), result.getLong("gateway_event_count"),
                result.getLong("matched_deposit_count"), result.getLong("verified_deposit_count"),
                result.getLong("wallet_credit_count"), result.getLong("ledger_entry_count"),
                result.getLong("open_exception_count"), result.getBigDecimal("provider_amount"),
                result.getBigDecimal("gateway_amount"), result.getBigDecimal("verified_amount"),
                result.getBigDecimal("wallet_credit_amount"), result.getBigDecimal("ledger_amount"),
                result.getTimestamp("generated_at").toInstant(), List.of(), List.of()) : null,
                java.sql.Date.valueOf(businessDate), timezone);
        if (report == null) {
            throw new NotFoundException("PAYMENT_GATEWAY_RECONCILIATION_NOT_FOUND",
                    "No reconciliation report exists for that business date and timezone");
        }
        List<Finding> savedRows = jdbc.query("""
                select finding_code, record_count, amount
                from payment_gateway_daily_reconciliation_findings
                where report_id=? order by finding_code
                """, (row, index) -> new Finding(row.getString("finding_code"),
                row.getLong("record_count"), row.getBigDecimal("amount")), report.reportId());
        List<Category> categories = savedRows.stream()
                .filter(row -> row.code().startsWith("CATEGORY_"))
                .map(row -> new Category(row.code().substring("CATEGORY_".length()),
                        row.recordCount(), row.amount())).toList();
        List<Finding> findings = savedRows.stream()
                .filter(row -> !row.code().startsWith("CATEGORY_")).toList();
        return new PaymentGatewayDailyReconciliationResponse(report.reportId(), report.businessDate(),
                report.businessTimezone(), report.periodStartUtc(), report.periodEndUtc(), report.status(),
                report.providerEvidenceCount(), report.gatewayEventCount(), report.matchedDepositCount(),
                report.verifiedDepositCount(), report.walletCreditCount(), report.ledgerEntryCount(),
                report.openExceptionCount(), report.providerAmount(), report.gatewayAmount(),
                report.verifiedAmount(), report.walletCreditAmount(), report.ledgerAmount(),
                report.generatedAt(), categories, findings);
    }

    private ProviderCoverage providerCoverage(Instant start, Instant end) {
        Timestamp from = Timestamp.from(start);
        Timestamp until = Timestamp.from(end);
        List<Long> requiredAccounts = jdbc.query("""
                select id from deposit_receiving_bank_accounts
                where payment_provider_code='TELEBIRR' and currency='ETB' and active=true
                union
                select receiving_bank_account_id from payment_gateway_events
                where payment_provider='TELEBIRR' and provider_transaction_at>=?
                  and provider_transaction_at<?
                union
                select receiving_bank_account_id from deposit_claims
                where receiving_bank_account_id is not null and submitted_at>=? and submitted_at<?
                union
                select receiving_bank_account_id from payment_gateway_provider_report_imports
                where coverage_start<? and coverage_end>?
                order by 1
                """, (row, index) -> row.getLong(1), from, until, from, until, until, from);
        if (requiredAccounts.isEmpty()) {
            return new ProviderCoverage(false, false, 0);
        }

        Map<Long, List<CoverageInterval>> intervalsByAccount = new java.util.HashMap<>();
        jdbc.query("""
                select receiving_bank_account_id, coverage_start, coverage_end
                from payment_gateway_provider_report_imports
                where coverage_start<? and coverage_end>?
                order by receiving_bank_account_id, coverage_start, coverage_end
                """, (row) -> {
            Long accountId = row.getLong("receiving_bank_account_id");
            intervalsByAccount.computeIfAbsent(accountId, ignored -> new ArrayList<>()).add(
                    new CoverageInterval(row.getTimestamp("coverage_start").toInstant(),
                            row.getTimestamp("coverage_end").toInstant()));
        }, until, from);

        boolean anyCoverage = false;
        int incompleteAccounts = 0;
        for (Long accountId : requiredAccounts) {
            Instant coveredUntil = start;
            List<CoverageInterval> intervals = intervalsByAccount.getOrDefault(accountId, List.of());
            anyCoverage |= !intervals.isEmpty();
            for (CoverageInterval interval : intervals) {
                if (!interval.end().isAfter(coveredUntil)) {
                    continue;
                }
                if (interval.start().isAfter(coveredUntil)) {
                    break;
                }
                coveredUntil = interval.end();
                if (!coveredUntil.isBefore(end)) {
                    break;
                }
            }
            if (coveredUntil.isBefore(end)) {
                incompleteAccounts++;
            }
        }
        return new ProviderCoverage(anyCoverage, incompleteAccounts == 0, incompleteAccounts);
    }

    private CountAmount aggregate(String sql, Object... args) {
        return jdbc.queryForObject(sql, (row, index) -> new CountAmount(
                row.getLong("record_count"), row.getBigDecimal("amount")), args);
    }

    private static void add(List<Finding> findings, String code, CountAmount amount) {
        if (amount.count() > 0) {
            findings.add(new Finding(code, amount.count(), amount.amount()));
        }
    }

    private static Category category(String code, CountAmount amount) {
        return new Category(code, amount.count(), amount.amount());
    }

    private record CountAmount(long count, BigDecimal amount) {
    }

    private record CoverageInterval(Instant start, Instant end) {
    }

    private record ProviderCoverage(boolean anyCoverage, boolean complete, int incompleteAccounts) {
    }
}
