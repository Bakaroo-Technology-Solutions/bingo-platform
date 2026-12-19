package com.bakaroo.bingo.backend.feature.notification.service;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;

public final class GameReminderPolicy {
    private GameReminderPolicy() { }

    public static boolean isExpired(Instant scheduledAt,Instant now,int expirationMinutes) {
        return scheduledAt.plusSeconds(expirationMinutes*60L).isBefore(now);
    }

    public static boolean isQuietNow(boolean enabled,LocalTime start,LocalTime end,String timezone,Instant now) {
        if(!enabled || start==null || end==null) return false;
        LocalTime time=LocalDateTime.ofInstant(now,ZoneId.of(timezone)).toLocalTime();
        return start.isBefore(end) ? !time.isBefore(start) && time.isBefore(end) : !time.isBefore(start) || time.isBefore(end);
    }

    public static boolean isEligible(String state,boolean roomActive,boolean roomEnabled,Instant currentStart,
            Instant startSnapshot,long currentVersion,long versionSnapshot,String userStatus,boolean player,
            boolean registered,boolean privateRoom,boolean publicMode,boolean optedIn,boolean roomSubscribed) {
        return "OPEN".equals(state) && roomActive && roomEnabled && currentStart.equals(startSnapshot)
                && currentVersion==versionSnapshot && "ACTIVE".equals(userStatus) && player
                && (registered || (!privateRoom && publicMode && optedIn && roomSubscribed));
    }
}
