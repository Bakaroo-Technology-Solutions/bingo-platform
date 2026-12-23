CREATE TABLE payment_gateway_health_settings (
    id TINYINT NOT NULL PRIMARY KEY,
    stale_after_minutes INT NOT NULL,
    offline_after_minutes INT NOT NULL,
    extended_offline_after_minutes INT NOT NULL,
    upload_stalled_after_minutes INT NOT NULL,
    configuration_version INT NOT NULL,
    updated_by_user_id BIGINT NULL,
    updated_at TIMESTAMP(6) NOT NULL,
    CONSTRAINT fk_gateway_health_settings_actor FOREIGN KEY (updated_by_user_id) REFERENCES users(id),
    CONSTRAINT ck_gateway_health_settings_singleton CHECK (id = 1),
    CONSTRAINT ck_gateway_health_settings_ranges CHECK (
        stale_after_minutes BETWEEN 45 AND 240 AND
        offline_after_minutes > stale_after_minutes AND offline_after_minutes <= 1440 AND
        extended_offline_after_minutes > offline_after_minutes AND extended_offline_after_minutes <= 10080 AND
        upload_stalled_after_minutes BETWEEN 15 AND 1440 AND configuration_version > 0
    )
) ENGINE=InnoDB;

INSERT INTO payment_gateway_health_settings
    (id, stale_after_minutes, offline_after_minutes, extended_offline_after_minutes,
     upload_stalled_after_minutes, configuration_version, updated_at)
VALUES (1, 45, 120, 360, 120, 1, UTC_TIMESTAMP(6));

ALTER TABLE payment_gateway_devices
    ADD COLUMN sms_permission_available BOOLEAN NULL;
