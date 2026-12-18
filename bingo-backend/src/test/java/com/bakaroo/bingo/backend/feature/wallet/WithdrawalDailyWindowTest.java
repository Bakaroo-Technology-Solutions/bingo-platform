package com.bakaroo.bingo.backend.feature.wallet;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.bakaroo.bingo.backend.feature.wallet.service.WithdrawalDailyWindow;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class WithdrawalDailyWindowTest {
    @Test
    void resetsAtAddisAbabaMidnightAndUsesAnInclusiveStart() {
        Instant before = Instant.parse("2026-12-04T20:59:59Z");
        Instant midnight = Instant.parse("2026-12-04T21:00:00Z");
        assertEquals(Instant.parse("2026-12-03T21:00:00Z"), WithdrawalDailyWindow.start(before));
        assertEquals(midnight, WithdrawalDailyWindow.start(midnight));
    }
}
