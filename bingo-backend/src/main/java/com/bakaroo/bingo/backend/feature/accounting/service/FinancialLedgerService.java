package com.bakaroo.bingo.backend.feature.accounting.service;

import com.bakaroo.bingo.backend.common.exception.BadRequestException;
import com.bakaroo.bingo.backend.common.exception.ConflictException;
import com.bakaroo.bingo.backend.common.exception.NotFoundException;
import com.bakaroo.bingo.backend.common.money.MoneyValues;
import java.math.BigDecimal;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.PreparedStatementCreator;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class FinancialLedgerService {
    private static final String TRANSFERABLE_WALLET_ACCOUNT = "PLAYER_WALLET_LIABILITY";
    private static final String PROMOTIONAL_WALLET_ACCOUNT = "PLAYER_PROMOTIONAL_WALLET_LIABILITY";

    private final JdbcTemplate jdbc;

    public FinancialLedgerService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public Long post(FinancialLedgerPosting posting) {
        JournalAssessment assessment = assess(posting);
        if (assessment.status() == JournalAssessment.Status.MATCHED) {
            return assessment.existingJournalId();
        }
        if (assessment.status() != JournalAssessment.Status.MISSING) {
            throw new ConflictException("LEDGER_SOURCE_EVENT_CONFLICT",
                    "A different journal is already posted for this source event: "
                            + String.join(", ", assessment.mismatchReasons()));
        }

        assertAccountsActive(posting.lines());
        String sql = """
                insert into financial_ledger_journals
                    (source_type, source_id, event_type, operation_id, posting_reference, currency,
                     description, synthetic, actor_user_id, reversal_of_journal_id, posted_at, created_at)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """;
        Instant createdAt = Instant.now();
        KeyHolder keyHolder = new GeneratedKeyHolder();
        PreparedStatementCreator statementCreator = connection -> {
            PreparedStatement statement = connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS);
            statement.setString(1, posting.sourceType());
            statement.setString(2, posting.sourceId());
            statement.setString(3, posting.eventType());
            statement.setString(4, posting.operationId());
            statement.setString(5, posting.postingReference());
            statement.setString(6, posting.currency());
            statement.setString(7, posting.description());
            statement.setBoolean(8, posting.synthetic());
            statement.setObject(9, posting.actorUserId());
            statement.setObject(10, posting.reversalOfJournalId());
            statement.setTimestamp(11, Timestamp.from(posting.postedAt()));
            statement.setTimestamp(12, Timestamp.from(createdAt));
            return statement;
        };
        try {
            jdbc.update(statementCreator, keyHolder);
        } catch (DuplicateKeyException exception) {
            throw new ConflictException("LEDGER_SOURCE_EVENT_CONFLICT",
                    "A concurrent request already posted this source event");
        }
        Number generatedId = keyHolder.getKey();
        if (generatedId == null) {
            throw new IllegalStateException("The database did not return the new financial journal ID");
        }
        long journalId = generatedId.longValue();
        for (int index = 0; index < posting.lines().size(); index++) {
            FinancialLedgerLine line = posting.lines().get(index);
            jdbc.update("""
                    insert into financial_ledger_journal_lines
                        (journal_id, line_number, account_code, wallet_owner_id,
                         debit_amount, credit_amount, currency)
                    values (?, ?, ?, ?, ?, ?, ?)
                    """, journalId, index + 1, line.accountCode(), line.walletOwnerId(),
                    MoneyValues.requireMoneyPrecision(line.debitAmount()),
                    MoneyValues.requireMoneyPrecision(line.creditAmount()), posting.currency());
        }
        return journalId;
    }

    /** Applies the same strict replay rules used by post without writing anything. */
    @Transactional(readOnly = true)
    public JournalAssessment assess(FinancialLedgerPosting posting) {
        validate(posting);
        ExistingJournal existing = findExisting(posting.sourceType(), posting.sourceId(), posting.eventType());
        if (existing == null) {
            return new JournalAssessment(JournalAssessment.Status.MISSING, null, null, List.of());
        }
        List<String> mismatches = mismatchReasons(existing, posting);
        return new JournalAssessment(mismatches.isEmpty() ? JournalAssessment.Status.MATCHED
                : JournalAssessment.Status.CONFLICTING, existing.id(), existing.actorUserId(), mismatches);
    }

    /** Reconciles an existing journal against its recorded actor when the source has no actor field. */
    @Transactional(readOnly = true)
    public JournalAssessment assessWithRecordedActor(FinancialLedgerPosting posting) {
        validate(posting);
        ExistingJournal existing = findExisting(posting.sourceType(), posting.sourceId(), posting.eventType());
        if (existing == null) {
            return new JournalAssessment(JournalAssessment.Status.MISSING, null, null, List.of());
        }
        List<String> mismatches = new java.util.ArrayList<>(
                mismatchReasons(existing, withActor(posting, existing.actorUserId())));
        if (existing.actorUserId() == null) {
            mismatches.add("recorded settlement actor is missing");
        }
        return new JournalAssessment(mismatches.isEmpty() ? JournalAssessment.Status.MATCHED
                : JournalAssessment.Status.CONFLICTING, existing.id(), existing.actorUserId(), mismatches);
    }

    private FinancialLedgerPosting withActor(FinancialLedgerPosting posting, Long actorUserId) {
        return new FinancialLedgerPosting(
                posting.sourceType(),
                posting.sourceId(),
                posting.eventType(),
                posting.operationId(),
                posting.postingReference(),
                posting.currency(),
                posting.description(),
                posting.synthetic(),
                actorUserId,
                posting.reversalOfJournalId(),
                posting.postedAt(),
                posting.lines());
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public Long reverse(Long journalId, String reason, Long actorUserId, Instant reversedAt) {
        ExistingJournal original = jdbc.query("""
                select id, source_type, source_id, event_type, operation_id, posting_reference, currency,
                       description, synthetic, actor_user_id, reversal_of_journal_id, posted_at
                from financial_ledger_journals where id=? for update
                """, result -> result.next()
                ? new ExistingJournal(result.getLong("id"), result.getString("source_type"),
                        result.getString("source_id"), result.getString("event_type"),
                        result.getString("operation_id"), result.getString("posting_reference"),
                        result.getString("currency"), result.getString("description"),
                        result.getBoolean("synthetic"), nullableLong(result, "actor_user_id"),
                        nullableLong(result, "reversal_of_journal_id"),
                        result.getTimestamp("posted_at").toInstant())
                : null, journalId);
        if (original == null) {
            throw new NotFoundException("LEDGER_JOURNAL_NOT_FOUND", "Financial journal not found");
        }
        if (original.reversalOfJournalId() != null) {
            throw new ConflictException("LEDGER_REVERSAL_NOT_ALLOWED", "A reversal journal cannot be reversed");
        }

        String reversalSourceId = journalId.toString();
        ExistingJournal existingReversal = findExisting("LEDGER_REVERSAL", reversalSourceId, "FULL_REVERSAL");
        List<FinancialLedgerLine> originalLines = readLines(journalId);
        List<FinancialLedgerLine> reversedLines = originalLines.stream()
                .map(line -> new FinancialLedgerLine(line.accountCode(), line.walletOwnerId(),
                        line.creditAmount(), line.debitAmount()))
                .toList();
        FinancialLedgerPosting reversal = new FinancialLedgerPosting(
                "LEDGER_REVERSAL",
                reversalSourceId,
                "FULL_REVERSAL",
                "LEDGER-REVERSAL-" + journalId,
                "REVERSAL-" + journalId,
                original.currency(),
                requireText(reason, "A reversal reason is required") + " (reversal of journal #" + journalId + ")",
                original.synthetic(),
                actorUserId,
                journalId,
                reversedAt == null ? Instant.now() : reversedAt,
                reversedLines);
        if (existingReversal != null) {
            if (!mismatchReasons(existingReversal, reversal).isEmpty()) {
                throw new ConflictException("LEDGER_REVERSAL_CONFLICT",
                        "A different reversal is already posted for this journal");
            }
            return existingReversal.id();
        }
        if (jdbc.queryForObject(
                "select count(*) from financial_ledger_journals where reversal_of_journal_id=?",
                Long.class, journalId) > 0) {
            throw new ConflictException("LEDGER_ALREADY_REVERSED", "The financial journal has already been reversed");
        }
        return post(reversal);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public Long reverseSource(String sourceType, String sourceId, String eventType, String reason,
            Long actorUserId, Instant reversedAt) {
        ExistingJournal original = findExisting(sourceType, sourceId, eventType);
        if (original == null) {
            throw new ConflictException("LEDGER_SOURCE_JOURNAL_NOT_FOUND",
                    "The original financial journal is required before this event can be reversed");
        }
        return reverse(original.id(), reason, actorUserId, reversedAt);
    }

    @Transactional(readOnly = true)
    public boolean hasSourceEvent(String sourceType, String sourceId, String eventType) {
        return findExisting(sourceType, sourceId, eventType) != null;
    }

    @Transactional(readOnly = true)
    public boolean hasReversal(Long journalId) {
        return jdbc.queryForObject(
                "select count(*) from financial_ledger_journals where reversal_of_journal_id=?",
                Long.class, journalId) > 0;
    }

    @Transactional(readOnly = true)
    public boolean hasReversalSource(String sourceType, String sourceId, String eventType) {
        ExistingJournal original = findExisting(sourceType, sourceId, eventType);
        return original != null && hasReversal(original.id());
    }

    private ExistingJournal findExisting(String sourceType, String sourceId, String eventType) {
        List<ExistingJournal> rows = jdbc.query("""
                select id, source_type, source_id, event_type, operation_id, posting_reference, currency,
                       description, synthetic, actor_user_id, reversal_of_journal_id, posted_at
                from financial_ledger_journals
                where source_type=? and source_id=? and event_type=?
                """, (result, rowNumber) -> new ExistingJournal(
                result.getLong("id"), result.getString("source_type"), result.getString("source_id"),
                result.getString("event_type"), result.getString("operation_id"),
                result.getString("posting_reference"), result.getString("currency"),
                result.getString("description"), result.getBoolean("synthetic"),
                nullableLong(result, "actor_user_id"), nullableLong(result, "reversal_of_journal_id"),
                result.getTimestamp("posted_at").toInstant()), sourceType, sourceId, eventType);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    private List<FinancialLedgerLine> readLines(Long journalId) {
        return jdbc.query("""
                select account_code, wallet_owner_id, debit_amount, credit_amount
                from financial_ledger_journal_lines where journal_id=? order by line_number
                """, (result, rowNumber) -> new FinancialLedgerLine(
                result.getString("account_code"), nullableLong(result, "wallet_owner_id"),
                result.getBigDecimal("debit_amount"), result.getBigDecimal("credit_amount")), journalId);
    }

    private List<String> mismatchReasons(ExistingJournal existing, FinancialLedgerPosting posting) {
        List<String> mismatches = new java.util.ArrayList<>();
        if (!Objects.equals(existing.currency(), posting.currency())) mismatches.add("currency differs");
        if (!Objects.equals(existing.description(), posting.description())) mismatches.add("description differs");
        if (existing.synthetic() != posting.synthetic()) mismatches.add("synthetic flag differs");
        if (!Objects.equals(existing.operationId(), posting.operationId())) mismatches.add("operation ID differs");
        if (!Objects.equals(existing.postingReference(), posting.postingReference())) mismatches.add("posting reference differs");
        if (!Objects.equals(existing.actorUserId(), posting.actorUserId())) mismatches.add("actor user ID differs");
        if (!Objects.equals(existing.reversalOfJournalId(), posting.reversalOfJournalId())) {
            mismatches.add("reversal journal ID differs");
        }
        List<FinancialLedgerLine> stored = readLines(existing.id());
        if (stored.size() != posting.lines().size()) {
            mismatches.add("journal line count differs");
            return List.copyOf(mismatches);
        }
        Comparator<FinancialLedgerLine> order = Comparator.comparing(FinancialLedgerLine::accountCode)
                .thenComparing(FinancialLedgerLine::walletOwnerId, Comparator.nullsFirst(Long::compareTo))
                .thenComparing(FinancialLedgerLine::debitAmount)
                .thenComparing(FinancialLedgerLine::creditAmount);
        List<FinancialLedgerLine> storedSorted = stored.stream().sorted(order).toList();
        List<FinancialLedgerLine> requestedSorted = posting.lines().stream().sorted(order).toList();
        for (int i = 0; i < storedSorted.size(); i++) {
            FinancialLedgerLine left = storedSorted.get(i);
            FinancialLedgerLine right = requestedSorted.get(i);
            if (!Objects.equals(left.accountCode(), right.accountCode())
                    || !Objects.equals(left.walletOwnerId(), right.walletOwnerId())
                    || left.debitAmount().compareTo(right.debitAmount()) != 0
                    || left.creditAmount().compareTo(right.creditAmount()) != 0) {
                mismatches.add("debit/credit lines differ");
                return List.copyOf(mismatches);
            }
        }
        return List.copyOf(mismatches);
    }

    private void assertAccountsActive(List<FinancialLedgerLine> lines) {
        List<String> accounts = lines.stream().map(FinancialLedgerLine::accountCode).distinct().toList();
        String placeholders = String.join(",", java.util.Collections.nCopies(accounts.size(), "?"));
        Integer activeCount = jdbc.queryForObject(
                "select count(*) from financial_ledger_accounts where active=true and account_code in ("
                        + placeholders + ")",
                Integer.class, accounts.toArray());
        if (activeCount == null || activeCount != accounts.size()) {
            throw new ConflictException("LEDGER_ACCOUNT_INACTIVE",
                    "Every journal line must use an active chart-of-accounts entry");
        }
    }

    void validate(FinancialLedgerPosting posting) {
        if (posting == null) throw new BadRequestException("LEDGER_POSTING_REQUIRED", "A journal posting is required");
        requireText(posting.sourceType(), "A source type is required");
        requireText(posting.sourceId(), "A source ID is required");
        requireText(posting.eventType(), "An event type is required");
        requireText(posting.description(), "A journal description is required");
        if (posting.sourceType().length() > 64 || posting.sourceId().length() > 120
                || posting.eventType().length() > 64
                || (posting.operationId() != null && posting.operationId().length() > 100)
                || (posting.postingReference() != null && posting.postingReference().length() > 120)) {
            throw new BadRequestException("LEDGER_POSTING_FIELD_TOO_LONG", "A journal source field exceeds its maximum length");
        }
        if (posting.currency() == null || !posting.currency().matches("[A-Z]{3}")) {
            throw new BadRequestException("LEDGER_CURRENCY_INVALID", "Journal currency must be a three-letter uppercase code");
        }
        if (posting.postedAt() == null) {
            throw new BadRequestException("LEDGER_POSTED_AT_REQUIRED", "A posting timestamp is required");
        }
        if (posting.lines() == null || posting.lines().size() < 2) {
            throw new BadRequestException("LEDGER_LINES_REQUIRED", "A journal must contain at least two lines");
        }

        BigDecimal debits = BigDecimal.ZERO.setScale(2);
        BigDecimal credits = BigDecimal.ZERO.setScale(2);
        for (FinancialLedgerLine line : posting.lines()) {
            if (line == null) throw new BadRequestException("LEDGER_LINE_REQUIRED", "Journal lines cannot be null");
            requireText(line.accountCode(), "An account code is required on every journal line");
            if (line.accountCode().length() > 80) {
                throw new BadRequestException("LEDGER_ACCOUNT_CODE_TOO_LONG", "Journal account code is too long");
            }
            BigDecimal debit = requireMoney(line.debitAmount());
            BigDecimal credit = requireMoney(line.creditAmount());
            if (debit.signum() < 0 || credit.signum() < 0
                    || (debit.signum() > 0) == (credit.signum() > 0)) {
                throw new BadRequestException("LEDGER_LINE_SIDE_INVALID",
                        "Each journal line must have exactly one positive debit or credit amount");
            }
            boolean walletLiability = TRANSFERABLE_WALLET_ACCOUNT.equals(line.accountCode())
                    || PROMOTIONAL_WALLET_ACCOUNT.equals(line.accountCode());
            if (walletLiability != (line.walletOwnerId() != null)) {
                throw new BadRequestException("LEDGER_WALLET_OWNER_REQUIRED",
                        "Wallet liability lines require a wallet owner and other accounts must not have one");
            }
            debits = debits.add(debit);
            credits = credits.add(credit);
        }
        if (debits.signum() <= 0 || debits.compareTo(credits) != 0) {
            throw new ConflictException("LEDGER_JOURNAL_UNBALANCED",
                    "Total journal debits must equal total journal credits and be greater than zero");
        }
    }

    private BigDecimal requireMoney(BigDecimal value) {
        try {
            return MoneyValues.requireMoneyPrecision(value);
        } catch (IllegalArgumentException exception) {
            throw new BadRequestException("LEDGER_AMOUNT_PRECISION_INVALID",
                    "Journal amounts must fit two decimal places without rounding");
        }
    }

    private String requireText(String value, String message) {
        if (value == null || value.isBlank()) {
            throw new BadRequestException("LEDGER_FIELD_REQUIRED", message);
        }
        return value.trim();
    }

    private static Long nullableLong(java.sql.ResultSet result, String column) throws java.sql.SQLException {
        Object value = result.getObject(column);
        return value == null ? null : ((Number) value).longValue();
    }

    private record ExistingJournal(
            Long id,
            String sourceType,
            String sourceId,
            String eventType,
            String operationId,
            String postingReference,
            String currency,
            String description,
            boolean synthetic,
            Long actorUserId,
            Long reversalOfJournalId,
            Instant postedAt) {
    }
}
