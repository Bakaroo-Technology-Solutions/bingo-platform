-- SMS network/service timestamp, local gateway capture time, and backend receipt
-- time are separate observations. Legacy queued events may have no capture time.
ALTER TABLE payment_gateway_events
    ADD COLUMN device_captured_at TIMESTAMP(6) NULL AFTER sms_received_at;
