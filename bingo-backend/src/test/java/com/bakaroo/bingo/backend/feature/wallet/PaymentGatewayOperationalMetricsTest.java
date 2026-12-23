package com.bakaroo.bingo.backend.feature.wallet;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.bakaroo.bingo.backend.feature.wallet.service.PaymentGatewayOperationalMetrics;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

class PaymentGatewayOperationalMetricsTest {
    @Test
    void recordsReceivedEventsAndDeviceSpecificDeliveryFailures() {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        PaymentGatewayOperationalMetrics metrics =
                new PaymentGatewayOperationalMetrics(registry, new JdbcTemplate());

        metrics.received();
        metrics.deviceDeliveryFailure("gateway-123");

        assertEquals(1.0, registry.get("bingo.payment_gateway.events.received").counter().count());
        assertEquals(1.0, registry.get("bingo.payment_gateway.device.delivery.failures")
                .tag("device_id", "gateway-123").counter().count());
    }
}
