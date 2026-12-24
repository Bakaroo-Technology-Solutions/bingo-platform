ALTER TABLE payment_gateway_audit_events
    DROP CHECK ck_payment_gateway_audit_action,
    ADD CONSTRAINT ck_payment_gateway_audit_action CHECK (action IN (
        'INVITATION_CREATED', 'INVITATION_REPLACED', 'DEVICE_REGISTERED', 'DEVICE_SUSPENDED',
        'DEVICE_ACTIVATED', 'CREDENTIAL_ROTATED', 'DEVICE_REVOKED',
        'ACCOUNT_ASSIGNMENT_CHANGED', 'ENROLLMENT_RECOVERED'
    ));
