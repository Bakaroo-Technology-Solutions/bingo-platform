package com.bakaroo.bingo.backend.feature.reporting.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import org.junit.jupiter.api.Test;

class ReportScheduleCalculatorTest {
    @Test
    void computesDailyNextRunAcrossDaylightSavingGap() {
        ZoneId zone=ZoneId.of("America/New_York");
        Instant after=Instant.parse("2026-03-08T06:00:00Z");
        Instant next=ReportScheduleCalculator.next(after,"DAILY",LocalTime.of(2,30),zone,null,null);
        assertEquals(Instant.parse("2026-03-08T07:30:00Z"),next);
    }

    @Test
    void weeklyNextRunUsesRequestedLocalDayAndTime() {
        ZoneId zone=ZoneId.of("Africa/Addis_Ababa");
        Instant after=Instant.parse("2026-01-05T08:00:00Z");
        Instant next=ReportScheduleCalculator.next(after,"WEEKLY",LocalTime.of(9,0),zone,1,null);
        assertTrue(next.isAfter(after));
        assertEquals(Instant.parse("2026-01-12T06:00:00Z"),next);
    }

    @Test
    void monthlyScheduleHasAStableValidDay() {
        ZoneId zone=ZoneId.of("UTC");
        Instant after=Instant.parse("2026-01-30T12:00:00Z");
        Instant next=ReportScheduleCalculator.next(after,"MONTHLY",LocalTime.of(6,0),zone,null,28);
        assertEquals(Instant.parse("2026-02-28T06:00:00Z"),next);
    }
}
