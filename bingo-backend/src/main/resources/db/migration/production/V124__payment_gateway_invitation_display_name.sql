ALTER TABLE payment_gateway_enrollment_invitations
    ADD COLUMN display_name VARCHAR(120) NULL AFTER payment_provider;
