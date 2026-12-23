package com.bakaroo.bingo.backend.feature.wallet.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class PaymentGatewayAdminQueryServiceTest {
    @Test
    void usesInclusiveStartAndExclusiveEndForTheAddisAbabaBusinessDay() {
        var window = PaymentGatewayAdminQueryService.businessDayWindow(LocalDate.of(2026, 3, 5));

        assertThat(window.start()).isEqualTo(Instant.parse("2026-03-04T21:00:00Z"));
        assertThat(window.end()).isEqualTo(Instant.parse("2026-03-05T21:00:00Z"));
        assertThat(PaymentGatewayAdminQueryService.businessDayWindow(LocalDate.of(2026, 3, 6)).start())
                .isEqualTo(window.end());
    }
}
