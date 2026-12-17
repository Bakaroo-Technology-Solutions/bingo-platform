package com.bakaroo.bingo.backend.feature.reporting.service;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;

/** Calendar-based schedule calculation. ZonedDateTime applies explicit Java DST gap/overlap rules. */
public final class ReportScheduleCalculator {
    private ReportScheduleCalculator() {}

    public static Instant next(Instant after, String frequency, LocalTime time, ZoneId zone,
            Integer dayOfWeek, Integer dayOfMonth) {
        LocalDate date = after.atZone(zone).toLocalDate();
        return switch (frequency) {
            case "DAILY" -> atOrAfter(date, time, zone, after);
            case "WEEKLY" -> weekly(date, time, zone, after, dayOfWeek);
            case "MONTHLY" -> monthly(date, time, zone, after, dayOfMonth);
            default -> throw new IllegalArgumentException("Unsupported report schedule frequency");
        };
    }

    private static Instant atOrAfter(LocalDate date, LocalTime time, ZoneId zone, Instant after) {
        ZonedDateTime candidate = date.atTime(time).atZone(zone);
        return candidate.toInstant().isAfter(after) ? candidate.toInstant()
                : date.plusDays(1).atTime(time).atZone(zone).toInstant();
    }

    private static Instant weekly(LocalDate date, LocalTime time, ZoneId zone, Instant after, Integer dayOfWeek) {
        DayOfWeek target = DayOfWeek.of(dayOfWeek);
        LocalDate next = date.with(java.time.temporal.TemporalAdjusters.nextOrSame(target));
        Instant candidate = next.atTime(time).atZone(zone).toInstant();
        if (!candidate.isAfter(after)) next = next.plusWeeks(1);
        return next.atTime(time).atZone(zone).toInstant();
    }

    private static Instant monthly(LocalDate date, LocalTime time, ZoneId zone, Instant after, Integer dayOfMonth) {
        LocalDate next = date.withDayOfMonth(dayOfMonth);
        Instant candidate = next.atTime(time).atZone(zone).toInstant();
        if (!candidate.isAfter(after)) next = next.plusMonths(1);
        return next.atTime(time).atZone(zone).toInstant();
    }
}
