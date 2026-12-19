package com.bakaroo.bingo.backend.feature.notification.service;

import com.bakaroo.bingo.backend.common.exception.BadRequestException;
import com.bakaroo.bingo.backend.feature.notification.dto.NotificationEventRequest;
import com.bakaroo.bingo.backend.feature.notification.dto.TemplatedNotificationEventRequest;
import com.bakaroo.bingo.backend.feature.notification.entity.NotificationCategory;
import com.bakaroo.bingo.backend.feature.notification.entity.NotificationPriority;
import com.bakaroo.bingo.backend.feature.notification.repository.NotificationEventRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.PreparedStatement;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.util.StringUtils;

/** Transactional outbox writer. Invoke from the transaction that commits the business change. */
@Service
public class NotificationEventService {
    private final NotificationEventRepository events;
    private final JdbcTemplate jdbc;
    private final ObjectMapper objectMapper;
    private final NotificationTemplateService templates;

    public NotificationEventService(NotificationEventRepository events, JdbcTemplate jdbc, ObjectMapper objectMapper,
            NotificationTemplateService templates) {
        this.events = events;
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
        this.templates = templates;
    }

    /** Renders and snapshots every supported language before persisting the outbox event. */
    @Transactional
    public long enqueueTemplated(TemplatedNotificationEventRequest request) {
        Map<String, NotificationTemplateRenderer.Rendered> rendered = templates.renderAll(
                request.eventType(), request.category(), request.variables());
        var en = rendered.get("en");
        var am = rendered.get("am");
        var ti = rendered.get("ti");
        return enqueueInternal(new NotificationEventRequest(request.eventKey(), request.eventType(), request.category(),
                request.priority(), request.recipientUserIds(), en.title(), am.title(), ti.title(), en.body(),
                am.body(), ti.body(), request.deepLink(), request.expiresAt(), request.variables()), rendered, false);
    }

    /** Isolates scheduler enqueue failures so a bounded retry can be committed independently. */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public long enqueueTemplatedIsolated(TemplatedNotificationEventRequest request) {
        return enqueueTemplated(request);
    }

    /** Fan out a public event to active players in SQL, avoiding an oversized recipient IN clause. */
    @Transactional
    public long enqueueTemplatedForActivePlayers(TemplatedNotificationEventRequest request) {
        return enqueueTemplatedForDeferredAudience(request, Map.of("audience", "ACTIVE_PLAYERS"));
    }

    /** Resolves ticket holders after commit so game draws never load or fan out a player list. */
    @Transactional
    public long enqueueTemplatedForSessionParticipants(TemplatedNotificationEventRequest request, long sessionId) {
        return enqueueTemplatedForDeferredAudience(request, Map.of("audience", "SESSION_TICKET_HOLDERS",
                "sessionId", sessionId));
    }

    private long enqueueTemplatedForDeferredAudience(TemplatedNotificationEventRequest request,
            Map<String, Object> audienceData) {
        Map<String, NotificationTemplateRenderer.Rendered> rendered = templates.renderAll(
                request.eventType(), request.category(), request.variables());
        var en = rendered.get("en"); var am = rendered.get("am"); var ti = rendered.get("ti");
        Map<String, Object> payload = new java.util.LinkedHashMap<>(request.variables());
        payload.putAll(audienceData);
        var broadcast = new NotificationEventRequest(request.eventKey(), request.eventType(), request.category(),
                request.priority(), List.of(), en.title(), am.title(), ti.title(), en.body(), am.body(), ti.body(),
                request.deepLink(), request.expiresAt(), payload);
        return enqueueInternal(broadcast, rendered, true);
    }

    @Transactional
    public void invalidateGameReminderSchedules(long sessionId) {
        jdbc.update("update game_notification_schedules set status = 'SKIPPED' where game_session_id = ? and status in ('PENDING','PROCESSING')", sessionId);
    }

    @Transactional
    public long enqueue(NotificationEventRequest request) {
        return enqueueInternal(request, null, false);
    }

    private long enqueueInternal(NotificationEventRequest request,
            Map<String, NotificationTemplateRenderer.Rendered> rendered, boolean deferredAudience) {
        validate(request, deferredAudience);
        List<Long> recipients = new LinkedHashSet<>(request.recipientUserIds()).stream().toList();
        int players = deferredAudience ? 0 : jdbc.queryForObject("""
                select count(distinct user_id) from user_roles where role = 'PLAYER' and user_id in (%s)
                """.formatted(recipients.stream().map(_ -> "?").collect(java.util.stream.Collectors.joining(","))),
                Integer.class, recipients.toArray());
        if (players != recipients.size()) {
            throw new BadRequestException("INVALID_NOTIFICATION_RECIPIENT", "Every recipient must be a player");
        }

        Instant now = Instant.now();
        String payload = safePayload(request.safePayload());
        long insertedEventId;
        try {
            insertedEventId = events.insert(request.eventKey(), request.eventType(), request.category(),
                    request.priority(), payload, now);
        } catch (DuplicateKeyException duplicate) {
            insertedEventId = events.findId(request.eventKey());
            long eventId = insertedEventId;
            Long existingNotification = jdbc.queryForObject(
                    "select id from notifications where event_id = ?", Long.class, eventId);
            return existingNotification;
        }
        final long eventId = insertedEventId;

        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            PreparedStatement statement = connection.prepareStatement("""
                    insert into notifications(event_id, category, priority, title_en, title_am, title_ti,
                        body_en, body_am, body_ti, deep_link, created_at, expires_at,
                        action_label_en, action_label_am, action_label_ti, push_title_en, push_title_am, push_title_ti,
                        push_body_en, push_body_am, push_body_ti)
                    values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """, new String[] {"id"});
            statement.setLong(1, eventId);
            statement.setString(2, request.category().name());
            statement.setString(3, request.priority().name());
            statement.setString(4, request.titleEn());
            statement.setString(5, request.titleAm());
            statement.setString(6, request.titleTi());
            statement.setString(7, request.bodyEn());
            statement.setString(8, request.bodyAm());
            statement.setString(9, request.bodyTi());
            statement.setString(10, request.deepLink());
            statement.setTimestamp(11, Timestamp.from(now));
            statement.setTimestamp(12, request.expiresAt() == null ? null : Timestamp.from(request.expiresAt()));
            var en = rendered == null ? null : rendered.get("en");
            var am = rendered == null ? null : rendered.get("am");
            var ti = rendered == null ? null : rendered.get("ti");
            statement.setString(13, en == null ? null : en.actionLabel());
            statement.setString(14, am == null ? null : am.actionLabel());
            statement.setString(15, ti == null ? null : ti.actionLabel());
            statement.setString(16, en == null ? null : en.pushTitle());
            statement.setString(17, am == null ? null : am.pushTitle());
            statement.setString(18, ti == null ? null : ti.pushTitle());
            statement.setString(19, en == null ? null : en.pushBody());
            statement.setString(20, am == null ? null : am.pushBody());
            statement.setString(21, ti == null ? null : ti.pushBody());
            return statement;
        }, keyHolder);
        long notificationId = keyHolder.getKey().longValue();
        for (Long userId : recipients) {
            jdbc.update("""
                    insert ignore into notification_recipients(notification_id, user_id, created_at)
                    values (?, ?, ?)
                    """, notificationId, userId, Timestamp.from(now));
        }
        return notificationId;
    }

    /** Adds the new published announcement and its player fanout to the same admin transaction. */
    @Transactional
    public void enqueuePublishedAnnouncement(long announcementId) {
        var rows = jdbc.query("""
                select title_en, title_am, body_en, body_am, created_at
                from player_announcements where id = ? and published = true
                """, (rs, row) -> new AnnouncementContent(rs.getString("title_en"), rs.getString("title_am"),
                        rs.getString("body_en"), rs.getString("body_am"), rs.getTimestamp("created_at").toInstant()),
                announcementId);
        if (rows.isEmpty() || jdbc.queryForList(
                "select id from notifications where legacy_announcement_id = ?", Long.class, announcementId).size() > 0) {
            return;
        }
        String key = "announcement:" + announcementId + ":published";
        long eventId;
        try {
            eventId = events.insert(key, "ANNOUNCEMENT_PUBLISHED", NotificationCategory.ANNOUNCEMENT,
                    NotificationPriority.NORMAL, "{}", Instant.now());
        } catch (DuplicateKeyException duplicate) {
            return;
        }
        AnnouncementContent content = rows.getFirst();
        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            PreparedStatement statement = connection.prepareStatement("""
                    insert into notifications(event_id, legacy_announcement_id, category, priority,
                        title_en, title_am, body_en, body_am, deep_link, created_at)
                    values (?, ?, 'ANNOUNCEMENT', 'NORMAL', ?, ?, ?, ?, '/messages', ?)
                    """, new String[] {"id"});
            statement.setLong(1, eventId);
            statement.setLong(2, announcementId);
            statement.setString(3, content.titleEn());
            statement.setString(4, content.titleAm());
            statement.setString(5, content.bodyEn());
            statement.setString(6, content.bodyAm());
            statement.setTimestamp(7, Timestamp.from(content.createdAt()));
            return statement;
        }, keyHolder);
        jdbc.update("""
                insert ignore into notification_recipients(notification_id, user_id, read_at, created_at)
                select ?, ur.user_id, null, ? from user_roles ur where ur.role = 'PLAYER'
                """, keyHolder.getKey().longValue(), Timestamp.from(content.createdAt()));
    }

    private record AnnouncementContent(String titleEn, String titleAm, String bodyEn, String bodyAm,
            Instant createdAt) { }

    private String safePayload(Map<String, Object> payload) {
        try {
            Map<String, Object> safe = payload == null ? Map.of() : payload;
            if (safe.size() > 20) {
                throw new BadRequestException("INVALID_NOTIFICATION_PAYLOAD", "Notification event data is invalid");
            }
            for (var entry : safe.entrySet()) {
                String key = entry.getKey();
                Object value = entry.getValue();
                if (key == null || !key.matches("[A-Za-z][A-Za-z0-9_]{0,39}")
                        || key.toLowerCase(java.util.Locale.ROOT).matches(".*(phone|email|token|password|secret|bank|evidence|pin|address).*")) {
                    throw new BadRequestException("INVALID_NOTIFICATION_PAYLOAD", "Notification event data is invalid");
                }
                if (value != null && !(value instanceof String || value instanceof Number || value instanceof Boolean)) {
                    throw new BadRequestException("INVALID_NOTIFICATION_PAYLOAD", "Notification event data is invalid");
                }
                if (value instanceof String text && text.length() > 256) {
                    throw new BadRequestException("INVALID_NOTIFICATION_PAYLOAD", "Notification event data is invalid");
                }
            }
            String encoded = objectMapper.writeValueAsString(safe);
            if (encoded.length() > 16_000) {
                throw new BadRequestException("NOTIFICATION_PAYLOAD_TOO_LARGE", "Notification event data is too large");
            }
            return encoded;
        } catch (JsonProcessingException exception) {
            throw new BadRequestException("INVALID_NOTIFICATION_PAYLOAD", "Notification event data is invalid");
        }
    }

    private static void validate(NotificationEventRequest request, boolean deferredAudience) {
        if (request == null || request.recipientUserIds() == null
                || (!deferredAudience && (request.recipientUserIds().isEmpty()
                || request.recipientUserIds().size() > 500 || request.recipientUserIds().stream().anyMatch(id -> id == null || id <= 0)))) {
            throw new BadRequestException("INVALID_NOTIFICATION_RECIPIENT", "Notification recipients are invalid");
        }
        if (!StringUtils.hasText(request.eventKey()) || request.eventKey().length() > 180
                || request.eventType() == null || !request.eventType().matches("[A-Z0-9_]{1,80}")
                || request.category() == null || request.priority() == null
                || !StringUtils.hasText(request.titleEn()) || request.titleEn().length() > 160
                || !StringUtils.hasText(request.bodyEn()) || request.bodyEn().length() > 2000) {
            throw new BadRequestException("INVALID_NOTIFICATION_EVENT", "Notification event is invalid");
        }
        if (request.recipientUserIds().stream().anyMatch(userId -> userId <= 0)) {
            throw new BadRequestException("INVALID_NOTIFICATION_RECIPIENT", "Notification recipients are invalid");
        }
        if (request.expiresAt() != null && !request.expiresAt().isAfter(Instant.now())) {
            throw new BadRequestException("INVALID_NOTIFICATION_EXPIRY", "Notification expiry must be in the future");
        }
        if (StringUtils.hasText(request.deepLink())
                && (!request.deepLink().startsWith("/") || request.deepLink().startsWith("//")
                    || request.deepLink().contains("\\") || request.deepLink().contains(".."))) {
            throw new BadRequestException("INVALID_NOTIFICATION_LINK", "Notification link must be an internal app path");
        }
    }
}
