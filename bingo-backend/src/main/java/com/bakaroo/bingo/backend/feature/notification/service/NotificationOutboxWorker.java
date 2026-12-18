package com.bakaroo.bingo.backend.feature.notification.service;

import com.bakaroo.bingo.backend.feature.notification.entity.NotificationEvent;
import com.bakaroo.bingo.backend.feature.notification.repository.NotificationEventRepository;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

@Service
public class NotificationOutboxWorker {
    private final JdbcTemplate jdbc;
    private final NotificationEventRepository events;
    private final boolean externalEnabled;
    private final ApplicationEventPublisher applicationEvents;

    public NotificationOutboxWorker(JdbcTemplate jdbc, NotificationEventRepository events,
            @Value("${app.notifications.external-delivery-enabled:false}") boolean externalEnabled) {
        this(jdbc, events, externalEnabled, null);
    }

    @Autowired
    public NotificationOutboxWorker(JdbcTemplate jdbc, NotificationEventRepository events,
            @Value("${app.notifications.external-delivery-enabled:false}") boolean externalEnabled,
            ApplicationEventPublisher applicationEvents) {
        this.jdbc = jdbc;
        this.events = events;
        this.externalEnabled = externalEnabled;
        this.applicationEvents = applicationEvents;
    }

    @Transactional
    public void dispatch(NotificationEvent event) {
        var notice = jdbc.queryForObject("select id, expires_at from notifications where event_id = ?",
                (rs, row) -> new Notice(rs.getLong("id"), rs.getTimestamp("expires_at") == null
                        ? null : rs.getTimestamp("expires_at").toInstant()), event.id());
        if (notice.expiresAt() != null && !notice.expiresAt().isAfter(Instant.now())) {
            events.markExpired(event.id());
            return;
        }
        Long notificationId = notice.id();
        String audience = jdbc.queryForObject(
                "select json_unquote(json_extract(payload_json, '$.audience')) from notification_events where id = ?",
                String.class, event.id());
        if ("ACTIVE_PLAYERS".equals(audience)) {
            jdbc.update("""
                    insert ignore into notification_recipients(notification_id, user_id, created_at)
                    select ?, u.id, current_timestamp(6) from users u join user_roles ur on ur.user_id = u.id
                    where ur.role = 'PLAYER' and u.status = 'ACTIVE'
                    """, notificationId);
        } else if ("SESSION_TICKET_HOLDERS".equals(audience)) {
            Long sessionId = jdbc.queryForObject(
                    "select cast(json_unquote(json_extract(payload_json, '$.sessionId')) as unsigned) from notification_events where id = ?",
                    Long.class, event.id());
            jdbc.update("""
                    insert ignore into notification_recipients(notification_id, user_id, created_at)
                    select ?, t.owner_id, current_timestamp(6) from bingo_tickets t
                    join users u on u.id = t.owner_id and u.status = 'ACTIVE'
                    join user_roles ur on ur.user_id = t.owner_id and ur.role = 'PLAYER'
                    where t.session_id = ? group by t.owner_id
                    """, notificationId, sessionId);
        }
        var recipients = jdbc.query("select id, user_id from notification_recipients where notification_id = ? order by id",
                (rs, row) -> new Recipient(rs.getLong("id"), rs.getLong("user_id")), notificationId);
        for (Recipient recipient : recipients) {
            var inAppDefault = jdbc.query("select enabled from notification_event_channel_defaults where event_type=? and channel='IN_APP'",
                    (rs, row) -> rs.getBoolean(1), event.eventType());
            boolean inAppEnabled = inAppDefault.isEmpty() || inAppDefault.getFirst();
            insertDelivery(recipient.id(), "IN_APP", inAppEnabled ? "SENT" : "SKIPPED", Instant.now());
            if (inAppEnabled && applicationEvents != null) {
                applicationEvents.publishEvent(new PlayerNotificationRealtimeEvent(recipient.userId(),
                        "NOTIFICATION_CREATED", notificationId));
            }
            insertExternalDelivery(recipient.id(), recipient.userId(), event.eventType(), event.category().name(), "PUSH");
            insertExternalDelivery(recipient.id(), recipient.userId(), event.eventType(), event.category().name(), "EMAIL");
        }
        events.markSent(event.id());
    }

    private void insertExternalDelivery(long recipientId, long userId, String eventType, String category, String channel) {
        Instant now = Instant.now();
        var eventDefaults = jdbc.query("""
                select enabled from notification_event_channel_defaults where event_type = ? and channel = ?
                """, (rs, row) -> rs.getBoolean(1), eventType, channel);
        Boolean defaultEnabled = eventDefaults.isEmpty() ? Boolean.FALSE : eventDefaults.getFirst();
        Integer ruleEnabled = jdbc.queryForObject("""
                select enabled from notification_rules where category = ? and channel = ?
                """, Integer.class, category, channel);
        var preferences = jdbc.query("""
                select enabled from notification_preferences where user_id = ? and category = ? and channel = ?
                """, (rs, row) -> rs.getBoolean(1), userId, category, channel);
        boolean preferenceEnabled = preferences.isEmpty()
                ? Boolean.TRUE.equals(defaultEnabled) : preferences.getFirst();
        if ("PUSH".equals(channel) && List.of("GAME_UPCOMING_REMINDER", "NEXT_GAME_AVAILABLE",
                "GAME_AVAILABLE", "GAME_REGISTRATION_OPENED").contains(eventType)) {
            Boolean optedPublic = jdbc.queryForObject("""
                    select exists(select 1 from notifications n
                        join notification_events ne on ne.id=n.event_id and ne.event_type in
                            ('GAME_UPCOMING_REMINDER','NEXT_GAME_AVAILABLE','GAME_AVAILABLE','GAME_REGISTRATION_OPENED')
                        join notification_recipients nr on nr.notification_id=n.id
                        join player_game_reminder_preferences gp on gp.user_id=nr.user_id and gp.enabled=1
                        where nr.id=? and not exists(select 1 from bingo_tickets t
                            where t.owner_id=nr.user_id and t.session_id=cast(substring(n.deep_link,8) as unsigned)))
                    """, Boolean.class, recipientId);
            if (Boolean.TRUE.equals(optedPublic)) preferenceEnabled = true;
        }
        if ("PUSH".equals(channel)) {
            Boolean globalPush = jdbc.query("select push_enabled from player_notification_settings where user_id=?",
                    rs -> rs.next() && rs.getBoolean(1), userId);
            preferenceEnabled = preferenceEnabled && Boolean.TRUE.equals(globalPush);
        }
        boolean enabled = externalEnabled && ruleEnabled != null && ruleEnabled == 1 && preferenceEnabled;
        insertDelivery(recipientId, channel, enabled ? "PENDING" : "SKIPPED", now);
    }

    private void insertDelivery(long recipientId, String channel, String status, Instant now) {
        jdbc.update("""
                insert ignore into notification_deliveries(recipient_id, channel, status, attempt_count,
                    available_at, created_at, last_error_code)
                values (?, ?, ?, 0, ?, ?, ?)
                """, recipientId, channel, status, Timestamp.from(now), Timestamp.from(now),
                status.equals("SKIPPED") ? "CHANNEL_DISABLED" : null);
    }

    private record Recipient(long id, long userId) { }
    record Notice(long id, Instant expiresAt) { }
}
