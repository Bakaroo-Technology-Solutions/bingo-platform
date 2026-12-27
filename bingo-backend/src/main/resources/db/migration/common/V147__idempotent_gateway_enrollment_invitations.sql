ALTER TABLE payment_gateway_enrollment_invitations
    ADD COLUMN request_key_hash CHAR(64) NULL,
    ADD COLUMN request_fingerprint CHAR(64) NULL;

CREATE UNIQUE INDEX uk_payment_gateway_invitation_request_key
    ON payment_gateway_enrollment_invitations (created_by_user_id, request_key_hash);
