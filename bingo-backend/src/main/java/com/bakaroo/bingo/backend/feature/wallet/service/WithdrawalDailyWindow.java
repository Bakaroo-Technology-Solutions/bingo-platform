package com.bakaroo.bingo.backend.feature.wallet.service;

import java.time.Instant;
import java.time.ZoneId;

/** ETB withdrawal limits reset at midnight in the business timezone. */
public final class WithdrawalDailyWindow {
    public static final ZoneId BUSINESS_ZONE = ZoneId.of("Africa/Addis_Ababa");

    private WithdrawalDailyWindow() {}

    public static Instant start(Instant now) {
        return now.atZone(BUSINESS_ZONE).toLocalDate().atStartOfDay(BUSINESS_ZONE).toInstant();
    }
}
