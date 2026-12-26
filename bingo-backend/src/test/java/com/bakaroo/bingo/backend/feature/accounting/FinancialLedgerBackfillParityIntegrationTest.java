package com.bakaroo.bingo.backend.feature.accounting;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.bakaroo.bingo.backend.MySqlIntegrationTest;
import com.bakaroo.bingo.backend.common.exception.ConflictException;
import com.bakaroo.bingo.backend.feature.accounting.service.FinancialLedgerBackfillService;
import com.bakaroo.bingo.backend.feature.accounting.service.FinancialLedgerLine;
import com.bakaroo.bingo.backend.feature.accounting.service.FinancialLedgerPosting;
import com.bakaroo.bingo.backend.feature.accounting.service.FinancialLedgerService;
import com.bakaroo.bingo.backend.feature.auth.service.BingoUserPrincipal;
import com.bakaroo.bingo.backend.feature.user.entity.User;
import com.bakaroo.bingo.backend.feature.user.repository.UserRepository;
import java.math.BigDecimal;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

@SpringBootTest
@ActiveProfiles("test")
@TestPropertySource(properties = { "app.accounting.backfill-enabled=true" })
class FinancialLedgerBackfillParityIntegrationTest extends MySqlIntegrationTest {
    @Autowired JdbcTemplate jdbc;
    @Autowired FinancialLedgerService ledger;
    @Autowired FinancialLedgerBackfillService backfill;
    @Autowired PlatformTransactionManager transactionManager;
    @Autowired UserRepository users;

    private final List<Long> ticketIds = new ArrayList<>();
    private final List<Long> transactionIds = new ArrayList<>();
    private final List<String> backfillPlanIds = new ArrayList<>();
    private long playerId;
    private final List<Long> financeActorIds = new ArrayList<>();
    private long roomId;
    private long sessionId;
    private long walletId;
    private String fixtureTag;

    @BeforeEach
    void setUp() {
        SecurityContextHolder.clearContext();
        fixtureTag = UUID.randomUUID().toString().substring(0, 8);
        Instant now = Instant.now();
        Timestamp timestamp = Timestamp.from(now);
        long phoneSuffix = Math.floorMod(UUID.randomUUID().getMostSignificantBits(), 1_000_000_000L);
        playerId = insertId("""
                insert into users (normalized_phone, display_name, password_hash, status, referral_code,
                    created_at, updated_at)
                values (?, ?, 'integration-test-hash', 'ACTIVE', ?, ?, ?)
                """, "+2519" + phoneSuffix, "Ledger parity player " + fixtureTag, referralCode(),
                timestamp, timestamp);
        financeActorIds.add(addFinanceActor("preparer", "FINANCE_OFFICER", List.of(
                "FINANCE_LEDGER_BACKFILL_PREVIEW", "FINANCE_LEDGER_BACKFILL_PREPARE")));
        financeActorIds.add(addFinanceActor("approver", "FINANCE_MANAGER", List.of(
                "FINANCE_LEDGER_BACKFILL_APPROVE")));
        financeActorIds.add(addFinanceActor("executor", "FINANCE_OFFICER", List.of(
                "FINANCE_LEDGER_BACKFILL_EXECUTE")));
        financeActorIds.add(addFinanceActor("executor2", "FINANCE_OFFICER", List.of(
                "FINANCE_LEDGER_BACKFILL_EXECUTE")));
        walletId = insertId("""
                insert into wallets (owner_id, currency, available_balance, promotional_balance, version, created_at, updated_at)
                values (?, 'ETB', 70.00, 0.00, 0, ?, ?)
                """, playerId, timestamp, timestamp);
        roomId = insertId("""
                insert into bingo_rooms (name, ticket_price, currency, timezone, schedule_rule, session_capacity,
                    max_tickets_per_player, ticket_sales_close_on_session_start, allow_multiple_winners_per_prize,
                    active, configured_patterns_json, configured_prizes_json, created_at, updated_at)
                values (?, 10.00, 'ETB', 'UTC', 'integration-test', 10, 3, true, true, true, '[]', '[]', ?, ?)
                """, "Ledger parity " + fixtureTag, timestamp, timestamp);
        sessionId = insertId("""
                insert into bingo_sessions (room_id, session_name, state, scheduled_start_at, ticket_price_snapshot,
                    currency_snapshot, session_capacity_snapshot, max_tickets_per_player_snapshot,
                    ticket_sales_close_on_session_start, allow_multiple_winners_per_prize,
                    patterns_snapshot_json, prizes_snapshot_json, created_at, updated_at)
                values (?, ?, 'SCHEDULED', ?, 10.00, 'ETB', 10, 3, true, true, '[]', '[]', ?, ?)
                """, roomId, "Ledger parity session " + fixtureTag, timestamp, timestamp, timestamp);

        long matchedTicket = addTicket(now, "matched");
        long missingTicket = addTicket(now.plusMillis(1), "missing");
        long conflictingTicket = addTicket(now.plusMillis(2), "conflicting");
        postExpectedLiveJournal(matchedTicket, "matched", now);
        postConflictingLiveJournal(conflictingTicket, "conflicting", now.plusMillis(2));
        // Keep the missing ticket as a legacy source row without a journal.
        assertTrue(missingTicket > 0);
    }

    @AfterEach
    void tearDown() {
        if (playerId == 0) return;
        SecurityContextHolder.clearContext();
        if (!backfillPlanIds.isEmpty()) {
            jdbc.update("delete from financial_ledger_backfill_plans where id in ("
                    + String.join(",", java.util.Collections.nCopies(backfillPlanIds.size(), "?")) + ")",
                    backfillPlanIds.toArray());
        }
        if (!ticketIds.isEmpty()) {
            String placeholders = String.join(",", java.util.Collections.nCopies(ticketIds.size(), "?"));
            jdbc.update("delete from financial_ledger_journal_lines where journal_id in "
                    + "(select id from financial_ledger_journals where source_type='BINGO_TICKET' and source_id in ("
                    + placeholders + "))", ticketIds.stream().map(String::valueOf).toArray());
            jdbc.update("delete from financial_ledger_journals where source_type='BINGO_TICKET' and source_id in ("
                    + placeholders + ")", ticketIds.stream().map(String::valueOf).toArray());
        }
        if (!transactionIds.isEmpty()) {
            jdbc.update("delete from wallet_transactions where id in ("
                    + String.join(",", java.util.Collections.nCopies(transactionIds.size(), "?")) + ")",
                    transactionIds.toArray());
        }
        if (!ticketIds.isEmpty()) {
            jdbc.update("delete from bingo_tickets where id in ("
                    + String.join(",", java.util.Collections.nCopies(ticketIds.size(), "?")) + ")",
                    ticketIds.toArray());
        }
        if (sessionId > 0) {
            jdbc.update("delete from bingo_historical_claim_recovery_assessments where session_id=?", sessionId);
            jdbc.update("delete from bingo_historical_claim_recovery_sessions where session_id=?", sessionId);
            jdbc.update("delete from bingo_sessions where id=?", sessionId);
        }
        if (roomId > 0) jdbc.update("delete from bingo_rooms where id=?", roomId);
        if (walletId > 0) jdbc.update("delete from wallets where id=?", walletId);
        List<Long> actorIds = new ArrayList<>(financeActorIds);
        actorIds.add(playerId);
        String actorPlaceholders = String.join(",", java.util.Collections.nCopies(actorIds.size(), "?"));
        jdbc.update("delete from audit_log_entries where actor_user_id in (" + actorPlaceholders + ")",
                actorIds.toArray());
        for (Long financeActorId : financeActorIds) {
            jdbc.update("delete from user_staff_permission_grants where user_id=?", financeActorId);
            jdbc.update("delete from user_staff_roles where user_id=?", financeActorId);
            jdbc.update("delete from users where id=?", financeActorId);
        }
        jdbc.update("delete from users where id=?", playerId);
        ticketIds.clear();
        transactionIds.clear();
        backfillPlanIds.clear();
    }

    @Test
    void previewAndApplyClassifySameSourcesAndConflictPreventsEveryWrite() {
        SecurityContextHolder.getContext().setAuthentication(authentication(0));
        var preview = backfill.dryRun();
        assertEquals(1, preview.journalsPlanned());
        assertEquals(1, preview.journalsMatched());
        assertEquals(1, preview.journalConflicts());
        assertTrue(preview.exceptions().stream().anyMatch(value -> value.contains("CONFLICTING")
                && value.contains("BINGO_TICKET") && value.contains("description differs")));
        assertTrue(preview.journalAssessments().stream().anyMatch(item -> item.sourceId()
                .equals(Long.toString(ticketIds.get(2))) && item.status().equals("CONFLICTING")));

        long before = countFixtureJournals();
        String planId = createApprovedPlan();
        ConflictException failure = assertThrows(ConflictException.class, () -> applyPlan(planId, 2));
        assertEquals("LEDGER_BACKFILL_UNRESOLVED_CANDIDATES", failure.getCode());
        assertEquals(before, countFixtureJournals(), "conflict must stop apply before any journal writes");

        removeConflictingFixtureJournal();

        ConflictException stale = assertThrows(ConflictException.class, () -> applyPlan(planId, 2));
        assertEquals("LEDGER_BACKFILL_PLAN_STALE", stale.getCode());

        SecurityContextHolder.getContext().setAuthentication(authentication(0));
        var cleanPreview = backfill.dryRun();
        assertEquals(2, cleanPreview.journalsPlanned());
        assertEquals(1, cleanPreview.journalsMatched());
        assertEquals(0, cleanPreview.journalConflicts());
        String cleanPlan = createApprovedPlan();
        var applied = applyPlan(cleanPlan, 2);
        assertEquals("APPLIED", applied.status());
        assertEquals(financeActorIds.get(2), applied.executorUserId());
        assertEquals(financeActorIds.get(1), applied.approverUserId());
        assertTrue(applied.resultingJournalIds().size() >= cleanPreview.journalsMatched());
        long afterApply = countFixtureJournals();

        var secondApply = applyPlan(cleanPlan, 2);
        assertEquals("APPLIED", secondApply.status());
        assertEquals(afterApply, countFixtureJournals());
        assertEquals(1, jdbc.queryForObject("select count(*) from audit_log_entries where action=? and operation_id=?",
                Integer.class, "FINANCIAL_LEDGER_BACKFILL_APPLIED", cleanPlan));
    }

    @Test
    void requiresApprovalAndDetectsChangedEvidenceBeforePosting() {
        String planId = createPlan();
        SecurityContextHolder.getContext().setAuthentication(authentication(2));
        long before = countFixtureJournals();
        ConflictException missingApproval = assertThrows(ConflictException.class,
                () -> backfill.applyApprovedPlan(planId, user(2)));
        assertEquals("LEDGER_BACKFILL_APPROVAL_REQUIRED", missingApproval.getCode());
        assertEquals(before, countFixtureJournals());

        SecurityContextHolder.clearContext();
        SecurityContextHolder.getContext().setAuthentication(authentication(1));
        String evidenceReference = "recon-evidence-" + fixtureTag;
        backfill.approvePlan(planId, user(1), evidenceReference);
        ConflictException changedApproval = assertThrows(ConflictException.class,
                () -> backfill.approvePlan(planId, user(1), "different-evidence"));
        assertEquals("LEDGER_BACKFILL_APPROVAL_CONFLICT", changedApproval.getCode());
        jdbc.update("update wallet_transactions set amount=amount+0.01 where id=?", transactionIds.getFirst());
        SecurityContextHolder.getContext().setAuthentication(authentication(2));
        ConflictException stale = assertThrows(ConflictException.class,
                () -> backfill.applyApprovedPlan(planId, user(2)));
        assertEquals("LEDGER_BACKFILL_PLAN_STALE", stale.getCode());
        assertEquals(before, countFixtureJournals(), "changed source evidence is rejected before journal writes");
    }

    @Test
    void serializesConcurrentAppliesOfOneApprovedPlan() throws Exception {
        removeConflictingFixtureJournal();
        String planId = createApprovedPlan();
        long before = countFixtureJournals();
        var pool = java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            var first = pool.submit(() -> applyPlan(planId, 2));
            var second = pool.submit(() -> applyPlan(planId, 3));
            assertEquals("APPLIED", first.get().status());
            assertEquals("APPLIED", second.get().status());
            assertEquals(1, jdbc.queryForObject("select count(*) from financial_ledger_backfill_plans "
                    + "where id=? and status='APPLIED'", Integer.class, planId));
            assertEquals(before + 2, countFixtureJournals());
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void enforcesDedicatedFinancePermissionForApprovalAndApply() {
        String planId = createPlan();
        SecurityContextHolder.getContext().setAuthentication(authentication(0));
        assertThrows(org.springframework.security.access.AccessDeniedException.class,
                () -> backfill.approvePlan(planId, user(0), "evidence"));
        assertThrows(org.springframework.security.access.AccessDeniedException.class,
                () -> backfill.applyApprovedPlan(planId, user(0)));
    }

    @Test
    void combinedFinanceRolesAndDirectGrantsStillCannotBypassThreePersonSeparation() {
        long preparerId = financeActorIds.get(0);
        jdbc.update("insert into user_staff_roles (user_id, role_key) values (?, 'FINANCE_MANAGER')", preparerId);
        jdbc.update("""
                insert into user_staff_permission_grants (user_id, permission_key)
                values (?, 'FINANCE_LEDGER_BACKFILL_APPROVE'), (?, 'FINANCE_LEDGER_BACKFILL_EXECUTE')
                """, preparerId, preparerId);

        String selfApprovalPlan = createPlan();
        SecurityContextHolder.getContext().setAuthentication(authentication(0));
        ConflictException selfApproval = assertThrows(ConflictException.class,
                () -> backfill.approvePlan(selfApprovalPlan, user(0), "reconciliation-" + fixtureTag));
        assertEquals("LEDGER_BACKFILL_SEPARATION_OF_DUTIES_REQUIRED", selfApproval.getCode());

        String approvedPlan = createApprovedPlan();
        long journalCountBefore = countFixtureJournals();
        SecurityContextHolder.getContext().setAuthentication(authentication(0));
        ConflictException selfExecution = assertThrows(ConflictException.class,
                () -> backfill.applyApprovedPlan(approvedPlan, user(0)));
        assertEquals("LEDGER_BACKFILL_SEPARATION_OF_DUTIES_REQUIRED", selfExecution.getCode());
        assertEquals(journalCountBefore, countFixtureJournals(),
                "multi-role self-execution must not post journals");
    }

    @Test
    void approverCannotExecuteTheBackfillTheyApproved() {
        String approvedPlan = createApprovedPlan();
        long approverId = financeActorIds.get(1);
        jdbc.update("insert into user_staff_roles (user_id, role_key) values (?, 'FINANCE_OFFICER')", approverId);
        jdbc.update("""
                insert into user_staff_permission_grants (user_id, permission_key)
                values (?, 'FINANCE_LEDGER_BACKFILL_EXECUTE')
                """, approverId);

        SecurityContextHolder.getContext().setAuthentication(authentication(1));
        ConflictException failure = assertThrows(ConflictException.class,
                () -> backfill.applyApprovedPlan(approvedPlan, user(1)));
        assertEquals("LEDGER_BACKFILL_SEPARATION_OF_DUTIES_REQUIRED", failure.getCode());
    }

    private String createApprovedPlan() {
        String planId = createPlan();
        SecurityContextHolder.clearContext();
        SecurityContextHolder.getContext().setAuthentication(authentication(1));
        backfill.approvePlan(planId, user(1), "reconciliation-" + fixtureTag);
        return planId;
    }

    private String createPlan() {
        SecurityContextHolder.getContext().setAuthentication(authentication(0));
        String planId = backfill.createPlan(user(0)).planId();
        backfillPlanIds.add(planId);
        return planId;
    }

    private void removeConflictingFixtureJournal() {
        long conflictingTicket = ticketIds.get(2);
        jdbc.update("delete from financial_ledger_journal_lines where journal_id in "
                + "(select id from financial_ledger_journals where source_type='BINGO_TICKET' and source_id=?)",
                Long.toString(conflictingTicket));
        jdbc.update("delete from financial_ledger_journals where source_type='BINGO_TICKET' and source_id=?",
                Long.toString(conflictingTicket));
    }

    private com.bakaroo.bingo.backend.feature.accounting.dto.FinancialLedgerBackfillPlanResponse applyPlan(
            String planId, int actorIndex) {
        User executor = user(actorIndex);
        SecurityContextHolder.getContext().setAuthentication(authentication(actorIndex));
        return backfill.applyApprovedPlan(planId, executor);
    }

    private UsernamePasswordAuthenticationToken authentication(int actorIndex) {
        BingoUserPrincipal principal = new BingoUserPrincipal(user(actorIndex));
        return new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities());
    }

    private User user(int actorIndex) {
        return users.findById(financeActorIds.get(actorIndex)).orElseThrow();
    }

    private long addFinanceActor(String label, String roleKey, List<String> directPermissions) {
        long suffix = Math.floorMod(UUID.randomUUID().getMostSignificantBits(), 1_000_000_000L);
        Timestamp now = Timestamp.from(Instant.now());
        long id = insertId("""
                insert into users (normalized_phone, display_name, password_hash, status, identity_type, referral_code,
                    created_at, updated_at)
                values (?, ?, 'integration-test-hash', 'ACTIVE', 'STAFF', ?, ?, ?)
                """, "+2518" + suffix, "Ledger " + label + " " + fixtureTag, referralCode(), now, now);
        jdbc.update("insert into user_staff_roles (user_id, role_key) values (?, ?)",
                id, roleKey);
        for (String permission : directPermissions) {
            jdbc.update("insert into user_staff_permission_grants (user_id, permission_key) values (?, ?)",
                    id, permission);
        }
        return id;
    }

    private String referralCode() {
        return UUID.randomUUID().toString().replace("-", "").substring(0, 6).toUpperCase(java.util.Locale.ROOT);
    }

    private long addTicket(Instant at, String label) {
        Timestamp timestamp = Timestamp.from(at);
        String operationId = UUID.randomUUID().toString();
        long ticketId = insertId("""
                insert into bingo_tickets (session_id, owner_id, public_ticket_code, operation_id, grid_json, purchased_at)
                values (?, ?, ?, ?, '{}', ?)
                """, sessionId, playerId, "LP" + fixtureTag + label, operationId, timestamp);
        ticketIds.add(ticketId);
        long transactionId = insertId("""
                insert into wallet_transactions (wallet_id, operation_id, transaction_type, amount,
                    balance_before, balance_after, transferable_balance_before, transferable_balance_after,
                    promotional_balance_before, promotional_balance_after, currency, reference_type, reference_id,
                    note, created_at)
                values (?, ?, 'TICKET_PURCHASE_DEBIT', 10.00, 70.00, 60.00, 70.00, 60.00, 0.00, 0.00,
                    'ETB', 'BINGO_TICKET', ?, 'legacy ticket purchase', ?)
                """, walletId, operationId, ticketId, timestamp);
        transactionIds.add(transactionId);
        return ticketId;
    }

    private void postExpectedLiveJournal(long ticketId, String label, Instant at) {
        FinancialLedgerPosting posting = ticketPosting(ticketId, "Ticket sale for session #" + sessionId
                + " ticket #" + ticketId, at);
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> ledger.post(posting));
    }

    private void postConflictingLiveJournal(long ticketId, String label, Instant at) {
        FinancialLedgerPosting posting = ticketPosting(ticketId, "Different description " + label, at);
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> ledger.post(posting));
    }

    private FinancialLedgerPosting ticketPosting(long ticketId, String description, Instant at) {
        String operationId = jdbc.queryForObject("select operation_id from wallet_transactions "
                + "where reference_type='BINGO_TICKET' and reference_id=?", String.class, ticketId);
        return new FinancialLedgerPosting("BINGO_TICKET", Long.toString(ticketId), "TICKET_SALE", operationId,
                "TICKET-SALE-" + ticketId, "ETB", description, false, playerId, null, at,
                List.of(FinancialLedgerLine.debit("PLAYER_WALLET_LIABILITY", playerId, new BigDecimal("10.00")),
                        FinancialLedgerLine.credit("TICKET_SALES_REVENUE", null, new BigDecimal("10.00"))));
    }

    private long countFixtureJournals() {
        return jdbc.queryForObject("select count(*) from financial_ledger_journals "
                + "where source_type='BINGO_TICKET' and source_id in ("
                + String.join(",", java.util.Collections.nCopies(ticketIds.size(), "?")) + ")",
                Long.class, ticketIds.stream().map(String::valueOf).toArray());
    }

    private long insertId(String sql, Object... args) {
        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            PreparedStatement statement = connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS);
            for (int index = 0; index < args.length; index++) statement.setObject(index + 1, args[index]);
            return statement;
        }, keyHolder);
        Number key = keyHolder.getKey();
        if (key == null) throw new IllegalStateException("MySQL did not return the fixture row ID");
        return key.longValue();
    }
}
