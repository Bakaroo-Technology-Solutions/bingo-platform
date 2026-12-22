package com.bakaroo.bingo.backend.feature.notification.service;

import com.bakaroo.bingo.backend.feature.notification.entity.NotificationCategory;
import com.bakaroo.bingo.backend.feature.notification.entity.NotificationChannel;
import java.util.EnumSet;
import org.springframework.jdbc.core.JdbcTemplate;

/** The single policy for durable inbox visibility and optional channel delivery. */
public final class NotificationEligibilityPolicy {
    private static final java.util.Set<String> PUBLIC_GAME_ANNOUNCEMENTS = java.util.Set.of(
            "NEXT_GAME_AVAILABLE", "GAME_AVAILABLE", "GAME_REGISTRATION_OPENED");
    private static final EnumSet<NotificationCategory> MANDATORY_HISTORY = EnumSet.of(
            NotificationCategory.DEPOSIT, NotificationCategory.WITHDRAWAL, NotificationCategory.WIN_CLAIM,
            NotificationCategory.PRIZE, NotificationCategory.WALLET, NotificationCategory.TICKET,
            NotificationCategory.ACCOUNT, NotificationCategory.SECURITY);

    /* Legacy announcements predate channel controls and remain available as history. */
    public static final String IN_APP_VISIBILITY_SQL = """
            (n.legacy_announcement_id is not null
             or n.category in (%s)
             or (coalesce((select r.enabled from notification_rules r where r.category=n.category and r.channel='IN_APP'),1)=1
                 and coalesce((select d.enabled from notification_event_channel_defaults d
                     join notification_events e on e.event_type=d.event_type and d.channel='IN_APP'
                     where e.id=n.event_id),1)=1
                 and coalesce((select p.enabled from notification_preferences p where p.user_id=nr.user_id
                     and p.category=n.category and p.channel='IN_APP'),1)=1))
            """.formatted(MANDATORY_HISTORY.stream().map(Enum::name)
                    .map(category -> "'" + category + "'").collect(java.util.stream.Collectors.joining(",")));

    private final JdbcTemplate jdbc;

    public NotificationEligibilityPolicy(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public static boolean mandatoryHistory(NotificationCategory category) {
        return category != null && MANDATORY_HISTORY.contains(category);
    }

    /** Public discovery pushes have a dedicated explicit opt-in, independent of reminder preferences. */
    public static boolean usesPublicGameOptIn(String eventType, NotificationChannel channel) {
        return channel == NotificationChannel.PUSH && PUBLIC_GAME_ANNOUNCEMENTS.contains(eventType);
    }

    public static boolean allows(NotificationChannel channel, boolean eventDefault, boolean adminRule,
            boolean playerPreference, boolean globalPush, boolean externalDeliveryEnabled) {
        if (channel == NotificationChannel.IN_APP) return eventDefault && adminRule && playerPreference;
        if (!externalDeliveryEnabled) return false;
        if (channel == NotificationChannel.PUSH) return eventDefault && adminRule && playerPreference && globalPush;
        return eventDefault && adminRule && playerPreference;
    }

    public boolean inApp(long userId, NotificationCategory category, String eventType) {
        if (mandatoryHistory(category)) return true;
        return optional(userId, category, eventType, NotificationChannel.IN_APP, false);
    }

    public boolean external(long userId, NotificationCategory category, String eventType,
            NotificationChannel channel, boolean globallyEnabled) {
        if (channel == NotificationChannel.IN_APP || !globallyEnabled) return false;
        return optional(userId, category, eventType, channel, channel == NotificationChannel.PUSH);
    }

    private boolean optional(long userId, NotificationCategory category, String eventType,
            NotificationChannel channel, boolean checkGlobalPush) {
        Boolean eventEnabled = value("select enabled from notification_event_channel_defaults where event_type=? and channel=?",
                eventType, channel.name());
        Boolean ruleEnabled = value("select enabled from notification_rules where category=? and channel=?",
                category.name(), channel.name());
        Boolean preferenceEnabled = usesPublicGameOptIn(eventType, channel)
                ? value("select enabled from player_game_reminder_preferences where user_id=?", userId)
                : value("select enabled from notification_preferences where user_id=? and category=? and channel=?",
                        userId, category.name(), channel.name());
        // Missing in-app configuration retains the established visibility default; missing remote
        // configuration fails closed because delivery outside the durable inbox is optional.
        boolean optionalRemote = channel != NotificationChannel.IN_APP;
        boolean playerEnabled = optionalRemote ? Boolean.TRUE.equals(preferenceEnabled) : !Boolean.FALSE.equals(preferenceEnabled);
        boolean allowed = allows(channel,
                optionalRemote ? Boolean.TRUE.equals(eventEnabled) : !Boolean.FALSE.equals(eventEnabled),
                optionalRemote ? Boolean.TRUE.equals(ruleEnabled) : !Boolean.FALSE.equals(ruleEnabled),
                playerEnabled, true, true);
        if (checkGlobalPush) {
            Boolean global = value("select push_enabled from player_notification_settings where user_id=?", userId);
            allowed &= Boolean.TRUE.equals(global);
        }
        return allowed;
    }

    /** Rechecks mutable reminder and audience state immediately before the provider call. */
    public boolean externalNotification(long notificationId, long userId, NotificationCategory category,
            String eventType, NotificationChannel channel, boolean globallyEnabled) {
        if (!external(userId, category, eventType, channel, globallyEnabled)) return false;
        if (channel != NotificationChannel.PUSH || !"GAME_UPCOMING_REMINDER".equals(eventType)) return true;
        // Reminder PUSH has two independent Admin controls: the event/channel default above and
        // the reminder feature setting here. Public opt-in is an audience preference only.
        Boolean reminderEnabled = value("select enabled and push_enabled from game_reminder_settings where id=1");
        if (!Boolean.TRUE.equals(reminderEnabled)) return false;
        ListRow state = jdbc.query("""
                select s.state='OPEN' and s.version=n.session_version
                       and s.scheduled_start_at=n.scheduled_start_at_snapshot
                       and r.active=1 and coalesce(o.enabled,1)=1
                       and u.status='ACTIVE'
                       and exists(select 1 from user_roles ur where ur.user_id=u.id and ur.role='PLAYER')
                       and exists(select 1 from game_reminder_intervals i where i.enabled=1
                           and i.minutes_before*60=n.reminder_offset_seconds)
                       and date_add(n.scheduled_at, interval gs.expiration_minutes minute) >= current_timestamp(6)
                       and (exists(select 1 from bingo_tickets t where t.session_id=s.id and t.owner_id=n.user_id)
                         or exists(select 1 from private_game_members gm where gm.room_id=s.room_id and gm.player_id=n.user_id)
                         or (r.private_room=0
                           and (select recipient_mode from game_reminder_settings where id=1)='REGISTERED_AND_OPTED_IN_PUBLIC'
                           and coalesce(o.recipient_mode,(select recipient_mode from game_reminder_settings where id=1))='REGISTERED_AND_OPTED_IN_PUBLIC'
                           and not exists(select 1 from bingo_tickets t where t.session_id=s.id and t.owner_id=n.user_id)
                           and exists(select 1 from player_game_reminder_preferences p where p.user_id=n.user_id and p.enabled=1)
                           and (exists(select 1 from player_game_room_subscriptions sub where sub.user_id=n.user_id
                                      and sub.room_id=s.room_id and sub.enabled=1)
                                or not exists(select 1 from player_game_room_subscriptions sub where sub.user_id=n.user_id))))
                from notifications no join notification_events e on e.id=no.event_id
                join game_notification_schedules n on e.event_key=concat('game-reminder:',n.game_session_id,':',
                    n.session_version,':',cast(unix_timestamp(n.scheduled_start_at_snapshot)*1000 as unsigned),':',
                    n.reminder_offset_seconds,':',n.user_id)
                    and n.user_id=? and e.event_type='GAME_UPCOMING_REMINDER'
                join bingo_sessions s on s.id=n.game_session_id join bingo_rooms r on r.id=s.room_id
                join users u on u.id=n.user_id left join game_reminder_room_overrides o on o.room_id=r.id
                cross join game_reminder_settings gs
                where no.id=? and n.notification_type='GAME_UPCOMING_REMINDER'
                limit 1
                """, (rs, row) -> new ListRow(rs.getBoolean(1)), userId, notificationId).stream().findFirst().orElse(null);
        return state != null && state.allowed();
    }

    private record ListRow(boolean allowed) { }

    private Boolean value(String sql, Object... args) {
        Boolean result = jdbc.query(sql, rs -> rs.next() ? rs.getBoolean(1) : null, args);
        return result;
    }

}
