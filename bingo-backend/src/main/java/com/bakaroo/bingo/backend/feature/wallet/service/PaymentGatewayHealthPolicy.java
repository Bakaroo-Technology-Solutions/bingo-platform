package com.bakaroo.bingo.backend.feature.wallet.service;

import java.time.Duration;
import java.time.Instant;
import org.springframework.stereotype.Component;

/** Shared timing and classification policy for every gateway health surface. */
@Component
public class PaymentGatewayHealthPolicy {
    public static final long DEFAULT_STALE_MINUTES = 45;
    public static final long DEFAULT_OFFLINE_MINUTES = 120;
    public static final long DEFAULT_EXTENDED_OFFLINE_MINUTES = 360;

    public String connectivity(String deviceStatus, Instant heartbeat, Instant now,
            long staleMinutes, long offlineMinutes) {
        if ("REVOKED".equals(deviceStatus)) return "REVOKED";
        if ("DISABLED".equals(deviceStatus) || "QUARANTINED".equals(deviceStatus)) return "SUSPENDED";
        if (heartbeat == null || heartbeat.isAfter(now)) return "OFFLINE";
        Duration age = Duration.between(heartbeat, now);
        if (age.compareTo(Duration.ofMinutes(staleMinutes)) <= 0) return "ONLINE";
        if (age.compareTo(Duration.ofMinutes(offlineMinutes)) <= 0) return "STALE";
        return "OFFLINE";
    }

    public boolean extendedOffline(Instant heartbeat, Instant now, long extendedMinutes) {
        return heartbeat == null || heartbeat.isAfter(now)
                || Duration.between(heartbeat, now).compareTo(Duration.ofMinutes(extendedMinutes)) > 0;
    }
}
