package com.bakaroo.bingo.backend.feature.wallet.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import org.junit.jupiter.api.Test;

class PaymentGatewayHealthPolicyTest {
    private final PaymentGatewayHealthPolicy policy = new PaymentGatewayHealthPolicy();
    private final Instant now = Instant.parse("2026-12-21T12:00:00Z");

    @Test
    void classifiesDelayedHeartbeatsUsingSharedThresholds() {
        assertThat(policy.connectivity("ACTIVE", now.minusSeconds(44 * 60L), now, 45, 120)).isEqualTo("ONLINE");
        assertThat(policy.connectivity("ACTIVE", now.minusSeconds(46 * 60L), now, 45, 120)).isEqualTo("STALE");
        assertThat(policy.connectivity("ACTIVE", now.minusSeconds(121 * 60L), now, 45, 120)).isEqualTo("OFFLINE");
        assertThat(policy.extendedOffline(now.minusSeconds(361 * 60L), now, 360)).isTrue();
    }

    @Test
    void suspensionAndRevocationTakePrecedenceOverFreshHeartbeat() {
        assertThat(policy.connectivity("DISABLED", now, now, 45, 120)).isEqualTo("SUSPENDED");
        assertThat(policy.connectivity("REVOKED", now, now, 45, 120)).isEqualTo("REVOKED");
    }

    @Test
    void futureAndMissingHeartbeatsAreNotReportedOnline() {
        assertThat(policy.connectivity("ACTIVE", null, now, 45, 120)).isEqualTo("OFFLINE");
        assertThat(policy.connectivity("ACTIVE", now.plusSeconds(1), now, 45, 120)).isEqualTo("OFFLINE");
    }
}
