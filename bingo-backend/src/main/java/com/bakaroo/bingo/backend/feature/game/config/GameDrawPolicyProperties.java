package com.bakaroo.bingo.backend.feature.game.config;

import jakarta.validation.constraints.Positive;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties(prefix = "app.game.draw-policy.validation")
public record GameDrawPolicyProperties(
        @Positive @DefaultValue("1") int minimumStandardIntervalSeconds,
        @Positive @DefaultValue("300") int maximumStandardIntervalSeconds,
        @Positive @DefaultValue("1") int minimumCallsBetweenPauses,
        @Positive @DefaultValue("75") int maximumCallsBetweenPauses,
        @Positive @DefaultValue("1") int minimumPauseIntervalSeconds,
        @Positive @DefaultValue("3600") int maximumPauseIntervalSeconds,
        @Positive @DefaultValue("1") int minimumClaimWindowSeconds,
        @Positive @DefaultValue("86400") int maximumClaimWindowSeconds) {

    public GameDrawPolicyProperties {
        if (minimumStandardIntervalSeconds > maximumStandardIntervalSeconds
                || minimumCallsBetweenPauses > maximumCallsBetweenPauses
                || minimumPauseIntervalSeconds > maximumPauseIntervalSeconds
                || minimumClaimWindowSeconds > maximumClaimWindowSeconds
                || maximumCallsBetweenPauses > 75) {
            throw new IllegalArgumentException("Game draw policy validation bounds are incompatible with game timing");
        }
    }
}
