SET @rename_deposit_receiving_accounts = IF(
    EXISTS (
        SELECT 1
        FROM information_schema.tables
        WHERE table_schema = DATABASE()
          AND table_name = 'float_receiving_bank_accounts'
    )
    AND NOT EXISTS (
        SELECT 1
        FROM information_schema.tables
        WHERE table_schema = DATABASE()
          AND table_name = 'deposit_receiving_bank_accounts'
    ),
    'RENAME TABLE float_receiving_bank_accounts TO deposit_receiving_bank_accounts',
    'SELECT 1'
);
PREPARE rename_deposit_receiving_accounts_statement FROM @rename_deposit_receiving_accounts;
EXECUTE rename_deposit_receiving_accounts_statement;
DEALLOCATE PREPARE rename_deposit_receiving_accounts_statement;

SET @rename_deposit_bank_statements = IF(
    EXISTS (
        SELECT 1
        FROM information_schema.tables
        WHERE table_schema = DATABASE()
          AND table_name = 'float_bank_statement_entries'
    )
    AND NOT EXISTS (
        SELECT 1
        FROM information_schema.tables
        WHERE table_schema = DATABASE()
          AND table_name = 'deposit_bank_statement_entries'
    ),
    'RENAME TABLE float_bank_statement_entries TO deposit_bank_statement_entries',
    'SELECT 1'
);
PREPARE rename_deposit_bank_statements_statement FROM @rename_deposit_bank_statements;
EXECUTE rename_deposit_bank_statements_statement;
DEALLOCATE PREPARE rename_deposit_bank_statements_statement;

CREATE TABLE IF NOT EXISTS deposit_verification_attempts (
    id bigint not null auto_increment,
    deposit_claim_id bigint not null,
    statement_entry_id bigint null,
    reviewer_user_id bigint not null,
    outcome varchar(40) not null,
    exception_reason varchar(500) null,
    evidence_source varchar(80) not null,
    created_at timestamp(6) not null,
    primary key (id),
    constraint fk_deposit_verification_claim foreign key (deposit_claim_id)
        references deposit_claims (id),
    constraint fk_deposit_verification_statement foreign key (statement_entry_id)
        references deposit_bank_statement_entries (id),
    constraint fk_deposit_verification_reviewer foreign key (reviewer_user_id)
        references users (id),
    constraint uk_deposit_verification_statement unique (statement_entry_id)
) engine=InnoDB;

INSERT INTO deposit_verification_attempts (
    id,
    deposit_claim_id,
    statement_entry_id,
    reviewer_user_id,
    outcome,
    exception_reason,
    evidence_source,
    created_at
)
SELECT
    id,
    deposit_claim_id,
    statement_entry_id,
    reviewer_user_id,
    outcome,
    exception_reason,
    evidence_source,
    created_at
FROM float_top_up_verification_attempts
WHERE deposit_claim_id IS NOT NULL
ON DUPLICATE KEY UPDATE
    deposit_claim_id = VALUES(deposit_claim_id),
    statement_entry_id = VALUES(statement_entry_id),
    reviewer_user_id = VALUES(reviewer_user_id),
    outcome = VALUES(outcome),
    exception_reason = VALUES(exception_reason),
    evidence_source = VALUES(evidence_source),
    created_at = VALUES(created_at);

SET @create_deposit_verification_index = IF(
    NOT EXISTS (
        SELECT 1
        FROM information_schema.statistics
        WHERE table_schema = DATABASE()
          AND table_name = 'deposit_verification_attempts'
          AND index_name = 'ix_deposit_verification_claim'
    ),
    'CREATE INDEX ix_deposit_verification_claim ON deposit_verification_attempts (deposit_claim_id, created_at)',
    'SELECT 1'
);
PREPARE create_deposit_verification_index_statement FROM @create_deposit_verification_index;
EXECUTE create_deposit_verification_index_statement;
DEALLOCATE PREPARE create_deposit_verification_index_statement;

DROP TABLE IF EXISTS float_accounting_journal_lines;
DROP TABLE IF EXISTS float_accounting_journals;
DROP TABLE IF EXISTS float_top_up_verification_attempts;
DROP TABLE IF EXISTS payout_verification_records;
DROP TABLE IF EXISTS agent_operations;
DROP TABLE IF EXISTS agent_float_top_up_requests;
DROP TABLE IF EXISTS commission_accruals;
DROP TABLE IF EXISTS agent_float_transactions;
DROP TABLE IF EXISTS agent_floats;
DROP TABLE IF EXISTS commission_rules;
DROP TABLE IF EXISTS float_bank_statement_entries;
DROP TABLE IF EXISTS float_receiving_bank_accounts;
DROP TABLE IF EXISTS bingo_agents;

DELETE users
FROM users
JOIN user_roles ON user_roles.user_id = users.id
WHERE user_roles.role = 'AGENT';

SET @drop_agent_pin_column = IF(
    EXISTS (
        SELECT 1
        FROM information_schema.columns
        WHERE table_schema = DATABASE()
          AND table_name = 'users'
          AND column_name = 'agent_pin_hash'
    ),
    'ALTER TABLE users DROP COLUMN agent_pin_hash',
    'SELECT 1'
);
PREPARE drop_agent_pin_column_statement FROM @drop_agent_pin_column;
EXECUTE drop_agent_pin_column_statement;
DEALLOCATE PREPARE drop_agent_pin_column_statement;

SET @drop_payout_code_index = IF(
    EXISTS (
        SELECT 1
        FROM information_schema.statistics
        WHERE table_schema = DATABASE()
          AND table_name = 'bingo_prize_entitlements'
          AND index_name = 'uk_bingo_prize_entitlements_payout_code'
    ),
    'ALTER TABLE bingo_prize_entitlements DROP INDEX uk_bingo_prize_entitlements_payout_code',
    'SELECT 1'
);
PREPARE drop_payout_code_index_statement FROM @drop_payout_code_index;
EXECUTE drop_payout_code_index_statement;
DEALLOCATE PREPARE drop_payout_code_index_statement;

SET @drop_payout_code_column = IF(
    EXISTS (
        SELECT 1
        FROM information_schema.columns
        WHERE table_schema = DATABASE()
          AND table_name = 'bingo_prize_entitlements'
          AND column_name = 'payout_code'
    ),
    'ALTER TABLE bingo_prize_entitlements DROP COLUMN payout_code',
    'SELECT 1'
);
PREPARE drop_payout_code_column_statement FROM @drop_payout_code_column;
EXECUTE drop_payout_code_column_statement;
DEALLOCATE PREPARE drop_payout_code_column_statement;
