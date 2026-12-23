ALTER TABLE payment_gateway_devices
    ADD COLUMN assignment_version INT NOT NULL DEFAULT 1,
    ADD COLUMN receiving_subscription_id BIGINT NULL,
    ADD COLUMN single_sim_authorized BOOLEAN NOT NULL DEFAULT FALSE,
    ADD CONSTRAINT ck_payment_gateway_assignment_version CHECK (assignment_version > 0),
    ADD CONSTRAINT ck_payment_gateway_subscription_id CHECK (
        receiving_subscription_id IS NULL OR receiving_subscription_id >= 0
    );

ALTER TABLE payment_gateway_enrollment_invitations
    ADD COLUMN receiving_subscription_id BIGINT NULL,
    ADD COLUMN single_sim_authorized BOOLEAN NOT NULL DEFAULT FALSE,
    ADD CONSTRAINT ck_payment_gateway_invitation_subscription_id CHECK (
        receiving_subscription_id IS NULL OR receiving_subscription_id >= 0
    );

UPDATE payment_gateway_enrollment_invitations
SET expires_at = LEAST(expires_at, UTC_TIMESTAMP(6))
WHERE used_at IS NULL;

CREATE TABLE payment_gateway_device_assignments (
    id BIGINT NOT NULL AUTO_INCREMENT,
    device_id BIGINT NOT NULL,
    assignment_version INT NOT NULL,
    payment_provider VARCHAR(32) NOT NULL,
    receiving_bank_account_id BIGINT NOT NULL,
    receiving_subscription_id BIGINT NULL,
    single_sim_authorized BOOLEAN NOT NULL,
    valid_from TIMESTAMP(6) NOT NULL,
    valid_until TIMESTAMP(6) NULL,
    changed_by_user_id BIGINT NULL,
    created_at TIMESTAMP(6) NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_payment_gateway_device_assignment_version
        UNIQUE (device_id, assignment_version),
    CONSTRAINT uk_payment_gateway_assignment_event_scope
        UNIQUE (device_id, assignment_version, receiving_bank_account_id, payment_provider),
    CONSTRAINT fk_payment_gateway_assignment_device
        FOREIGN KEY (device_id) REFERENCES payment_gateway_devices (id),
    CONSTRAINT fk_payment_gateway_assignment_account
        FOREIGN KEY (receiving_bank_account_id) REFERENCES deposit_receiving_bank_accounts (id),
    CONSTRAINT fk_payment_gateway_assignment_actor
        FOREIGN KEY (changed_by_user_id) REFERENCES users (id),
    CONSTRAINT ck_payment_gateway_assignment_version_positive CHECK (assignment_version > 0),
    CONSTRAINT ck_payment_gateway_assignment_provider CHECK (payment_provider = 'TELEBIRR'),
    CONSTRAINT ck_payment_gateway_assignment_subscription_id CHECK (
        receiving_subscription_id IS NULL OR receiving_subscription_id >= 0
    ),
    CONSTRAINT ck_payment_gateway_assignment_window CHECK (
        valid_until IS NULL OR valid_until > valid_from
    )
) ENGINE=InnoDB;

INSERT INTO payment_gateway_device_assignments (
    device_id,
    assignment_version,
    payment_provider,
    receiving_bank_account_id,
    receiving_subscription_id,
    single_sim_authorized,
    valid_from,
    changed_by_user_id,
    created_at
)
SELECT id,
       assignment_version,
       payment_provider,
       receiving_bank_account_id,
       receiving_subscription_id,
       single_sim_authorized,
       registered_at,
       registered_by_user_id,
       registered_at
FROM payment_gateway_devices;

ALTER TABLE payment_gateway_events
    ADD COLUMN assignment_version INT NOT NULL DEFAULT 1,
    ADD COLUMN device_subscription_id BIGINT NULL,
    ADD CONSTRAINT ck_payment_gateway_event_subscription_id CHECK (
        device_subscription_id IS NULL OR device_subscription_id >= 0
    );

ALTER TABLE payment_gateway_events
    DROP FOREIGN KEY fk_payment_gateway_event_device_scope,
    ADD CONSTRAINT fk_payment_gateway_event_assignment_scope
        FOREIGN KEY (
            gateway_device_id,
            assignment_version,
            receiving_bank_account_id,
            payment_provider
        )
        REFERENCES payment_gateway_device_assignments (
            device_id,
            assignment_version,
            receiving_bank_account_id,
            payment_provider
        );

CREATE INDEX ix_payment_gateway_event_assignment
    ON payment_gateway_events (gateway_device_id, assignment_version, id);

ALTER TABLE payment_gateway_audit_events
    DROP CHECK ck_payment_gateway_audit_action,
    ADD CONSTRAINT ck_payment_gateway_audit_action CHECK (action IN (
        'INVITATION_CREATED', 'DEVICE_REGISTERED', 'DEVICE_SUSPENDED',
        'DEVICE_ACTIVATED', 'CREDENTIAL_ROTATED', 'DEVICE_REVOKED',
        'ACCOUNT_ASSIGNMENT_CHANGED'
    ));
