package com.bakaroo.bingo.backend.feature.wallet.repository;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

@Entity
@Table(name = "signup_reward_device_registrations")
public class SignupRewardDeviceRegistrationRow {

    @Id
    @Column(name = "device_fingerprint", length = 64, nullable = false)
    private String deviceFingerprint;

    @Column(name = "first_player_id")
    private Long firstPlayerId;

    @Column(name = "registered_at", nullable = false)
    private Instant registeredAt;

    protected SignupRewardDeviceRegistrationRow() {
    }
}
