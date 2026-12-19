package com.bakaroo.bingo.backend.feature.notification.service;

import com.bakaroo.bingo.backend.feature.notification.entity.NotificationCategory;
import com.bakaroo.bingo.backend.feature.notification.entity.NotificationPriority;
import java.util.EnumSet;
import java.util.Set;

/** Timing rules for optional external delivery. Eligibility and device permissions are checked separately. */
public final class NotificationTimingPolicy {
    public enum Timing { IMMEDIATE, CONFIGURABLE, FREQUENCY_LIMITED }

    private static final Set<NotificationCategory> IMMEDIATE = EnumSet.of(
            NotificationCategory.DEPOSIT, NotificationCategory.WITHDRAWAL,
            NotificationCategory.WIN_CLAIM, NotificationCategory.PRIZE,
            NotificationCategory.WALLET, NotificationCategory.TICKET,
            NotificationCategory.SECURITY);
    private static final Set<NotificationCategory> FREQUENCY_LIMITED = EnumSet.of(
            NotificationCategory.GAME, NotificationCategory.PRIVATE_GAME,
            NotificationCategory.ANNOUNCEMENT, NotificationCategory.REWARD,
            NotificationCategory.SYSTEM);
    private static final Set<String> IMMEDIATE_ACCOUNT_EVENTS = Set.of(
            "PLAYER_SECURITY_EVENT", "ACCOUNT_SECURITY_EVENT", "LOGIN_SECURITY_ALERT",
            "PASSWORD_CHANGED", "ACCOUNT_COMPROMISED");

    private NotificationTimingPolicy() { }

    public static Timing timing(NotificationCategory category, String eventType, NotificationPriority priority) {
        if (priority == NotificationPriority.HIGH || priority == NotificationPriority.CRITICAL
                || IMMEDIATE.contains(category)
                || (category == NotificationCategory.ACCOUNT && IMMEDIATE_ACCOUNT_EVENTS.contains(eventType))) {
            return Timing.IMMEDIATE;
        }
        if (FREQUENCY_LIMITED.contains(category)) return Timing.FREQUENCY_LIMITED;
        return Timing.CONFIGURABLE;
    }

    /** Frequency windows are isolated by exact category; unrelated events cannot throttle one another. */
    public static String frequencyBucket(NotificationCategory category) {
        return category.name();
    }
}
