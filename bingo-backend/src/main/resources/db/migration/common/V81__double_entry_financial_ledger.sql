CREATE TABLE financial_ledger_accounts (
    account_code VARCHAR(80) NOT NULL,
    account_name VARCHAR(120) NOT NULL,
    account_type VARCHAR(16) NOT NULL,
    normal_balance VARCHAR(6) NOT NULL,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMP(6) NOT NULL,
    PRIMARY KEY (account_code),
    CONSTRAINT ck_financial_ledger_account_type
        CHECK (account_type IN ('ASSET', 'LIABILITY', 'EQUITY', 'REVENUE', 'EXPENSE', 'CLEARING')),
    CONSTRAINT ck_financial_ledger_account_normal_balance
        CHECK (normal_balance IN ('DEBIT', 'CREDIT'))
) ENGINE=InnoDB;

CREATE TABLE financial_ledger_journals (
    id BIGINT NOT NULL AUTO_INCREMENT,
    source_type VARCHAR(64) NOT NULL,
    source_id VARCHAR(120) NOT NULL,
    event_type VARCHAR(64) NOT NULL,
    operation_id VARCHAR(100) NULL,
    posting_reference VARCHAR(120) NULL,
    currency VARCHAR(3) NOT NULL,
    description VARCHAR(500) NOT NULL,
    synthetic BOOLEAN NOT NULL DEFAULT FALSE,
    actor_user_id BIGINT NULL,
    reversal_of_journal_id BIGINT NULL,
    posted_at TIMESTAMP(6) NOT NULL,
    created_at TIMESTAMP(6) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_financial_ledger_source_event (source_type, source_id, event_type),
    UNIQUE KEY uk_financial_ledger_posting_reference (posting_reference),
    UNIQUE KEY uk_financial_ledger_reversal_source (reversal_of_journal_id),
    UNIQUE KEY uk_financial_ledger_id_currency (id, currency),
    KEY ix_financial_ledger_posted_at (posted_at, id),
    KEY ix_financial_ledger_source (source_type, source_id),
    CONSTRAINT fk_financial_ledger_actor FOREIGN KEY (actor_user_id) REFERENCES users (id),
    CONSTRAINT fk_financial_ledger_reversal FOREIGN KEY (reversal_of_journal_id)
        REFERENCES financial_ledger_journals (id),
    CONSTRAINT ck_financial_ledger_currency CHECK (currency = UPPER(currency))
) ENGINE=InnoDB;

CREATE TABLE financial_ledger_journal_lines (
    id BIGINT NOT NULL AUTO_INCREMENT,
    journal_id BIGINT NOT NULL,
    line_number INT NOT NULL,
    account_code VARCHAR(80) NOT NULL,
    wallet_owner_id BIGINT NULL,
    debit_amount DECIMAL(19,2) NOT NULL DEFAULT 0.00,
    credit_amount DECIMAL(19,2) NOT NULL DEFAULT 0.00,
    currency VARCHAR(3) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_financial_ledger_line_number (journal_id, line_number),
    KEY ix_financial_ledger_account_currency (account_code, currency, journal_id),
    KEY ix_financial_ledger_wallet_currency (wallet_owner_id, account_code, currency, journal_id),
    CONSTRAINT fk_financial_ledger_line_journal_currency
        FOREIGN KEY (journal_id, currency)
        REFERENCES financial_ledger_journals (id, currency),
    CONSTRAINT fk_financial_ledger_line_account
        FOREIGN KEY (account_code) REFERENCES financial_ledger_accounts (account_code),
    CONSTRAINT fk_financial_ledger_line_wallet_owner
        FOREIGN KEY (wallet_owner_id) REFERENCES users (id),
    CONSTRAINT ck_financial_ledger_line_number CHECK (line_number > 0),
    CONSTRAINT ck_financial_ledger_line_amount_side CHECK (
        (debit_amount > 0 AND credit_amount = 0.00)
        OR (credit_amount > 0 AND debit_amount = 0.00)
    )
) ENGINE=InnoDB;

INSERT INTO financial_ledger_accounts
    (account_code, account_name, account_type, normal_balance, active, created_at)
VALUES
    ('BANK_CASH_ASSET', 'Bank and cash assets', 'ASSET', 'DEBIT', TRUE, CURRENT_TIMESTAMP(6)),
    ('PLAYER_WALLET_LIABILITY', 'Player transferable wallet liabilities', 'LIABILITY', 'CREDIT', TRUE, CURRENT_TIMESTAMP(6)),
    ('PLAYER_PROMOTIONAL_WALLET_LIABILITY', 'Player promotional wallet liabilities', 'LIABILITY', 'CREDIT', TRUE, CURRENT_TIMESTAMP(6)),
    ('WITHDRAWAL_PAYABLE', 'Pending player withdrawals', 'LIABILITY', 'CREDIT', TRUE, CURRENT_TIMESTAMP(6)),
    ('WITHDRAWAL_SUSPENSE', 'Unreconciled external withdrawal movements', 'LIABILITY', 'CREDIT', TRUE, CURRENT_TIMESTAMP(6)),
    ('PRIZE_PAYABLE', 'Approved player prize entitlements', 'LIABILITY', 'CREDIT', TRUE, CURRENT_TIMESTAMP(6)),
    ('PRIZE_SUSPENSE', 'Rejected or expired prize liabilities awaiting disposition', 'LIABILITY', 'CREDIT', TRUE, CURRENT_TIMESTAMP(6)),
    ('TICKET_SALES_REVENUE', 'Gross bingo ticket sales', 'REVENUE', 'CREDIT', TRUE, CURRENT_TIMESTAMP(6)),
    ('PRIZE_EXPENSE', 'Bingo prize expense', 'EXPENSE', 'DEBIT', TRUE, CURRENT_TIMESTAMP(6)),
    ('PROMOTIONAL_REWARD_EXPENSE', 'Player promotional rewards', 'EXPENSE', 'DEBIT', TRUE, CURRENT_TIMESTAMP(6)),
    ('WALLET_ADJUSTMENT_CLEARING', 'Approved wallet adjustment offset', 'CLEARING', 'DEBIT', TRUE, CURRENT_TIMESTAMP(6)),
    ('OPERATING_EXPENSE', 'Actual platform and game operating costs', 'EXPENSE', 'DEBIT', TRUE, CURRENT_TIMESTAMP(6)),
    ('OPENING_BALANCE_EQUITY', 'Approved ledger opening balance reconciliation', 'EQUITY', 'CREDIT', TRUE, CURRENT_TIMESTAMP(6));
