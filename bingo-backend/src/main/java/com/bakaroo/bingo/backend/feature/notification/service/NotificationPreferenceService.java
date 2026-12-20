package com.bakaroo.bingo.backend.feature.notification.service;

import com.bakaroo.bingo.backend.common.exception.BadRequestException;
import com.bakaroo.bingo.backend.feature.notification.dto.PlayerNotificationPreferences;
import com.bakaroo.bingo.backend.feature.notification.dto.PlayerNotificationPreferences.Category;
import com.bakaroo.bingo.backend.feature.notification.dto.PlayerNotificationPreferences.CategoryPreference;
import com.bakaroo.bingo.backend.feature.notification.entity.NotificationCategory;
import com.bakaroo.bingo.backend.feature.notification.entity.NotificationChannel;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class NotificationPreferenceService {
    private static final Map<Category, List<NotificationCategory>> CATEGORY_MAP = Map.of(
            Category.FINANCIAL, List.of(NotificationCategory.DEPOSIT, NotificationCategory.WITHDRAWAL,
                    NotificationCategory.WALLET, NotificationCategory.TICKET),
            Category.CLAIMS_PRIZES, List.of(NotificationCategory.WIN_CLAIM, NotificationCategory.PRIZE),
            Category.ACCOUNT_SECURITY, List.of(NotificationCategory.ACCOUNT, NotificationCategory.SECURITY),
            Category.GAME_REMINDERS, List.of(NotificationCategory.GAME),
            Category.PUBLIC_GAME_ANNOUNCEMENTS, List.of(NotificationCategory.GAME),
            Category.PRIVATE_GAME_INVITATIONS, List.of(NotificationCategory.PRIVATE_GAME),
            Category.REWARDS, List.of(NotificationCategory.REWARD),
            Category.SUPPORT, List.of(NotificationCategory.SUPPORT),
            Category.GENERAL_ANNOUNCEMENTS, List.of(NotificationCategory.ANNOUNCEMENT, NotificationCategory.SYSTEM));
    private final JdbcTemplate jdbc;
    private final GameReminderScheduler gameReminders;

    public NotificationPreferenceService(JdbcTemplate jdbc, GameReminderScheduler gameReminders) {
        this.jdbc = jdbc;
        this.gameReminders = gameReminders;
    }

    @Transactional(readOnly = true)
    public PlayerNotificationPreferences get(long userId) {
        var settings = jdbc.query("select push_enabled, timezone, quiet_hours_enabled, quiet_start, quiet_end, frequency_limit_hours from player_notification_settings where user_id=?",
                (rs, n) -> new Object[] { rs.getBoolean(1), rs.getString(2), rs.getBoolean(3),
                        rs.getTime(4) == null ? null : rs.getTime(4).toLocalTime(),
                        rs.getTime(5) == null ? null : rs.getTime(5).toLocalTime(), rs.getInt(6) }, userId);
        Object[] row = settings.isEmpty() ? new Object[] {false, "UTC", false, null, null, 0} : settings.getFirst();
        List<CategoryPreference> categories = new ArrayList<>();
        for (Category category : Category.values()) {
            List<Boolean> pushValues = new ArrayList<>();
            List<Boolean> emailValues = new ArrayList<>();
            for (NotificationCategory nativeCategory : CATEGORY_MAP.get(category)) {
                Boolean savedPush = value(userId, nativeCategory, NotificationChannel.PUSH);
                Boolean savedEmail = value(userId, nativeCategory, NotificationChannel.EMAIL);
                pushValues.add(savedPush);
                emailValues.add(savedEmail);
            }
            categories.add(new CategoryPreference(category, groupedPreferenceEnabled(pushValues),
                    groupedPreferenceEnabled(emailValues)));
        }
        Boolean publicOptIn = jdbc.query("select enabled from player_game_reminder_preferences where user_id=?",
                rs -> rs.next() ? rs.getBoolean(1) : null, userId);
        categories.replaceAll(c -> c.key() == Category.PUBLIC_GAME_ANNOUNCEMENTS
                ? new CategoryPreference(c.key(), Boolean.TRUE.equals(publicOptIn), false) : c);
        return new PlayerNotificationPreferences((boolean) row[0], (String) row[1], (boolean) row[2],
                (java.time.LocalTime) row[3], (java.time.LocalTime) row[4], (int) row[5],
                Boolean.TRUE.equals(publicOptIn), false, List.copyOf(categories));
    }

    @Transactional
    public PlayerNotificationPreferences update(long userId, PlayerNotificationPreferences request) {
        if (request == null || request.categories() == null || request.categories().size() != Category.values().length)
            throw invalid();
        if (request.emailSupported()) throw invalid();
        try { ZoneId.of(request.timezone()); } catch (RuntimeException badZone) { throw invalid(); }
        if (request.quietHoursEnabled() && (request.quietStart() == null || request.quietEnd() == null
                || request.quietStart().equals(request.quietEnd()))) throw invalid();
        if (request.frequencyLimitHours() < 0 || request.frequencyLimitHours() > 24) throw invalid();
        if (request.categories().stream().anyMatch(java.util.Objects::isNull)
                || request.categories().stream().map(CategoryPreference::key).anyMatch(java.util.Objects::isNull)
                || request.categories().stream().map(CategoryPreference::key).distinct().count() != Category.values().length
                || request.categories().size() != Category.values().length) throw invalid();
        boolean publicCategoryOptIn = request.categories().stream()
                .filter(category -> category.key() == Category.PUBLIC_GAME_ANNOUNCEMENTS)
                .findFirst().orElseThrow(NotificationPreferenceService::invalid).pushEnabled();
        if (request.publicGamePushEnabled() != publicCategoryOptIn) throw invalid();
        if (request.categories().stream().anyMatch(CategoryPreference::emailEnabled)) throw invalid();

        Instant now = Instant.now();
        jdbc.update("""
                insert into player_notification_settings(user_id,push_enabled,timezone,quiet_hours_enabled,quiet_start,quiet_end,frequency_limit_hours,updated_at)
                values (?,?,?,?,?,?,?,?) on duplicate key update push_enabled=values(push_enabled),timezone=values(timezone),
                quiet_hours_enabled=values(quiet_hours_enabled),quiet_start=values(quiet_start),quiet_end=values(quiet_end),
                frequency_limit_hours=values(frequency_limit_hours),updated_at=values(updated_at)
                """, userId, request.pushEnabled(), request.timezone(), request.quietHoursEnabled(), request.quietStart(),
                request.quietEnd(), request.frequencyLimitHours(), Timestamp.from(now));
        for (CategoryPreference preference : request.categories()) {
            if (preference.key() == Category.PUBLIC_GAME_ANNOUNCEMENTS) {
                gameReminders.setPublicOptIn(userId, preference.pushEnabled());
                continue;
            }
            for (NotificationCategory category : CATEGORY_MAP.get(preference.key())) {
                save(userId, category, NotificationChannel.PUSH, preference.pushEnabled(), now);
            }
        }
        return get(userId);
    }

    private Boolean value(long userId, NotificationCategory category, NotificationChannel channel) {
        return jdbc.query("select enabled from notification_preferences where user_id=? and category=? and channel=?",
                rs -> rs.next() ? rs.getBoolean(1) : null, userId, category.name(), channel.name());
    }

    private void save(long userId, NotificationCategory category, NotificationChannel channel, boolean enabled, Instant now) {
        jdbc.update("""
                insert into notification_preferences(user_id,category,channel,enabled,updated_at) values (?,?,?,?,?)
                on duplicate key update enabled=values(enabled),updated_at=values(updated_at)
                """, userId, category.name(), channel.name(), enabled, Timestamp.from(now));
    }

    private static BadRequestException invalid() {
        return new BadRequestException("INVALID_NOTIFICATION_PREFERENCES", "Notification preferences are invalid");
    }

    static boolean groupedPreferenceEnabled(List<Boolean> values) {
        return !values.isEmpty() && values.stream().allMatch(Boolean.TRUE::equals);
    }
}
