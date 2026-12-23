ALTER TABLE payment_gateway_devices
    ADD COLUMN credential_public_key VARBINARY(512) NULL,
    ADD COLUMN previous_credential_key_id CHAR(64) NULL,
    ADD COLUMN previous_credential_public_key VARBINARY(512) NULL,
    ADD COLUMN previous_credential_expires_at TIMESTAMP(6) NULL,
    ADD COLUMN credential_generation INT NOT NULL DEFAULT 0,
    ADD COLUMN last_successful_event_delivery_at TIMESTAMP(6) NULL,
    ADD COLUMN pending_event_count INT NOT NULL DEFAULT 0,
    ADD CONSTRAINT uk_payment_gateway_credential_key_id UNIQUE (credential_key_id),
    ADD CONSTRAINT ck_payment_gateway_credential_generation CHECK (credential_generation >= 0),
    ADD CONSTRAINT ck_payment_gateway_pending_events CHECK (pending_event_count >= 0),
    ADD CONSTRAINT ck_payment_gateway_public_key CHECK (
        (credential_type IS NULL AND credential_key_id IS NULL AND credential_public_key IS NULL)
        OR
        (credential_type = 'EC_P256' AND credential_key_id IS NOT NULL AND credential_public_key IS NOT NULL)
    ),
    ADD CONSTRAINT ck_payment_gateway_previous_credential CHECK (
        (previous_credential_key_id IS NULL AND previous_credential_public_key IS NULL
            AND previous_credential_expires_at IS NULL)
        OR
        (previous_credential_key_id IS NOT NULL AND previous_credential_public_key IS NOT NULL
            AND previous_credential_expires_at IS NOT NULL)
    );

CREATE TABLE payment_gateway_enrollment_invitations (
    id BIGINT NOT NULL AUTO_INCREMENT,
    invitation_identifier CHAR(36) NOT NULL,
    token_hash CHAR(64) NOT NULL,
    payment_provider VARCHAR(32) NOT NULL,
    receiving_bank_account_id BIGINT NOT NULL,
    expires_at TIMESTAMP(6) NOT NULL,
    created_by_user_id BIGINT NOT NULL,
    created_at TIMESTAMP(6) NOT NULL,
    used_at TIMESTAMP(6) NULL,
    used_by_device_id BIGINT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_payment_gateway_invitation_identifier UNIQUE (invitation_identifier),
    CONSTRAINT uk_payment_gateway_invitation_token_hash UNIQUE (token_hash),
    CONSTRAINT fk_payment_gateway_invitation_account
        FOREIGN KEY (receiving_bank_account_id) REFERENCES deposit_receiving_bank_accounts (id),
    CONSTRAINT fk_payment_gateway_invitation_creator
        FOREIGN KEY (created_by_user_id) REFERENCES users (id),
    CONSTRAINT fk_payment_gateway_invitation_device
        FOREIGN KEY (used_by_device_id) REFERENCES payment_gateway_devices (id),
    CONSTRAINT ck_payment_gateway_invitation_provider CHECK (payment_provider = 'TELEBIRR'),
    CONSTRAINT ck_payment_gateway_invitation_use CHECK (
        (used_at IS NULL AND used_by_device_id IS NULL)
        OR (used_at IS NOT NULL AND used_by_device_id IS NOT NULL)
    )
) ENGINE=InnoDB;

CREATE INDEX ix_payment_gateway_invitation_expiry
    ON payment_gateway_enrollment_invitations (expires_at, used_at);

CREATE TABLE payment_gateway_request_nonces (
    device_id BIGINT NOT NULL,
    request_nonce VARCHAR(64) NOT NULL,
    received_at TIMESTAMP(6) NOT NULL,
    PRIMARY KEY (device_id, request_nonce),
    CONSTRAINT fk_payment_gateway_nonce_device
        FOREIGN KEY (device_id) REFERENCES payment_gateway_devices (id)
) ENGINE=InnoDB;

CREATE INDEX ix_payment_gateway_nonce_retention
    ON payment_gateway_request_nonces (received_at);

CREATE TABLE payment_gateway_rate_windows (
    device_id BIGINT NOT NULL,
    window_minute BIGINT NOT NULL,
    request_count INT NOT NULL DEFAULT 0,
    PRIMARY KEY (device_id, window_minute),
    CONSTRAINT fk_payment_gateway_rate_device
        FOREIGN KEY (device_id) REFERENCES payment_gateway_devices (id),
    CONSTRAINT ck_payment_gateway_rate_count CHECK (request_count >= 0)
) ENGINE=InnoDB;

CREATE INDEX ix_payment_gateway_rate_retention
    ON payment_gateway_rate_windows (window_minute);

CREATE TABLE payment_gateway_enrollment_rate_windows (
    client_fingerprint CHAR(64) NOT NULL,
    window_minute BIGINT NOT NULL,
    request_count INT NOT NULL DEFAULT 0,
    PRIMARY KEY (client_fingerprint, window_minute),
    CONSTRAINT ck_payment_gateway_enrollment_rate_count CHECK (request_count >= 0)
) ENGINE=InnoDB;

CREATE INDEX ix_payment_gateway_enrollment_rate_retention
    ON payment_gateway_enrollment_rate_windows (window_minute);

CREATE TABLE payment_gateway_audit_events (
    id BIGINT NOT NULL AUTO_INCREMENT,
    device_id BIGINT NULL,
    actor_user_id BIGINT NULL,
    actor_system VARCHAR(80) NULL,
    action VARCHAR(40) NOT NULL,
    payment_provider VARCHAR(32) NOT NULL,
    receiving_bank_account_id BIGINT NOT NULL,
    credential_fingerprint CHAR(64) NULL,
    occurred_at TIMESTAMP(6) NOT NULL,
    metadata_json JSON NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT ck_payment_gateway_audit_action CHECK (action IN (
        'INVITATION_CREATED', 'DEVICE_REGISTERED', 'DEVICE_SUSPENDED',
        'DEVICE_ACTIVATED', 'CREDENTIAL_ROTATED', 'DEVICE_REVOKED'
    )),
    CONSTRAINT ck_payment_gateway_audit_fingerprint CHECK (
        credential_fingerprint IS NULL OR credential_fingerprint REGEXP '^[0-9A-Fa-f]{64}$'
    ),
    CONSTRAINT ck_payment_gateway_audit_actor CHECK (
        (actor_user_id IS NOT NULL) <> (actor_system IS NOT NULL)
    )
) ENGINE=InnoDB;

CREATE INDEX ix_payment_gateway_audit_device_time
    ON payment_gateway_audit_events (device_id, occurred_at, id);

CREATE TRIGGER trg_payment_gateway_audit_no_update
BEFORE UPDATE ON payment_gateway_audit_events
FOR EACH ROW SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Payment gateway audit events are immutable';

CREATE TRIGGER trg_payment_gateway_audit_no_delete
BEFORE DELETE ON payment_gateway_audit_events
FOR EACH ROW SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Payment gateway audit events are immutable';
