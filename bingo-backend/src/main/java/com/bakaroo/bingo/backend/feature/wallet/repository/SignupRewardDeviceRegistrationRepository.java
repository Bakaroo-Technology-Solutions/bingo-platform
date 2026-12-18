package com.bakaroo.bingo.backend.feature.wallet.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface SignupRewardDeviceRegistrationRepository extends JpaRepository<SignupRewardDeviceRegistrationRow, String> {

    @Modifying
    @Query(value = """
            insert ignore into signup_reward_device_registrations
                (device_fingerprint, first_player_id, registered_at)
            values (:fingerprint, :playerId, current_timestamp(6))
            """, nativeQuery = true)
    int reserveIfUnused(@Param("fingerprint") String fingerprint, @Param("playerId") Long playerId);
}
