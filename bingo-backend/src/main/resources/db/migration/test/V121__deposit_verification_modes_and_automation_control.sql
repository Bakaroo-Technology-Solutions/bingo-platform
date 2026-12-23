ALTER TABLE deposit_claims
    ADD COLUMN verification_mode VARCHAR(24) NOT NULL DEFAULT 'MANUAL',
    ADD CONSTRAINT ck_deposit_claim_verification_mode CHECK (
        verification_mode IN ('MANUAL', 'SMS_ASSISTED', 'AUTOMATIC_VERIFIED')
    );

CREATE TABLE deposit_automation_control (
    id TINYINT NOT NULL,
    paused BOOLEAN NOT NULL DEFAULT TRUE,
    version BIGINT NOT NULL DEFAULT 1,
    updated_by_user_id BIGINT NULL,
    updated_at TIMESTAMP(6) NOT NULL,
    update_reason VARCHAR(500) NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT ck_deposit_automation_control_singleton CHECK (id = 1),
    CONSTRAINT ck_deposit_automation_control_version CHECK (version > 0),
    CONSTRAINT fk_deposit_automation_control_admin
        FOREIGN KEY (updated_by_user_id) REFERENCES users (id)
) ENGINE=InnoDB;

INSERT INTO deposit_automation_control
    (id, paused, version, updated_by_user_id, updated_at, update_reason)
VALUES
    (1, TRUE, 1, NULL, UTC_TIMESTAMP(6),
     'Automatic deposit approval is disabled pending trusted verification and policy authorization');
