package com.bakaroo.bingo.backend.feature.notification.service;

import com.bakaroo.bingo.backend.feature.notification.entity.NotificationEvent;
import com.bakaroo.bingo.backend.feature.notification.repository.NotificationEventRepository;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** Resumable, page-bounded outbox fanout. Every page commits independently. */
@Service
public class NotificationOutboxWorker {
    private static final int DEFAULT_PAGE_SIZE = 500;
    private final JdbcTemplate jdbc;
    private final NotificationEventRepository events;
    private final boolean externalEnabled;
    private final ApplicationEventPublisher applicationEvents;
    private final int leaseSeconds;
    private final int pageSize;
    private final TransactionTemplate pageTransaction;

    /** Kept for small unit tests that call dispatch directly without a Spring transaction manager. */
    public NotificationOutboxWorker(JdbcTemplate jdbc, NotificationEventRepository events, boolean externalEnabled) {
        this(jdbc, events, externalEnabled, null, 60, DEFAULT_PAGE_SIZE, (TransactionTemplate) null);
    }

    @Autowired
    public NotificationOutboxWorker(JdbcTemplate jdbc, NotificationEventRepository events,
            @Value("${app.notifications.external-delivery-enabled:false}") boolean externalEnabled,
            ApplicationEventPublisher applicationEvents,
            @Value("${app.notifications.lease-seconds:60}") int leaseSeconds,
            @Value("${app.notifications.broadcast.page-size:500}") int pageSize,
            PlatformTransactionManager transactionManager) {
        this(jdbc, events, externalEnabled, applicationEvents, leaseSeconds, pageSize,
                new TransactionTemplate(transactionManager));
    }

    private NotificationOutboxWorker(JdbcTemplate jdbc, NotificationEventRepository events, boolean externalEnabled,
            ApplicationEventPublisher applicationEvents, int leaseSeconds, int pageSize, TransactionTemplate pageTransaction) {
        this.jdbc = jdbc;
        this.events = events;
        this.externalEnabled = externalEnabled;
        this.applicationEvents = applicationEvents;
        this.leaseSeconds = Math.max(5, leaseSeconds);
        this.pageSize = Math.max(1, Math.min(2_000, pageSize));
        this.pageTransaction = pageTransaction;
    }

    public void dispatch(NotificationEvent event) {
        if (event.claimToken() == null) return;
        while (true) {
            Boolean complete = pageTransaction == null
                    ? processPage(event)
                    : pageTransaction.execute(status -> processPage(event));
            if (!Boolean.FALSE.equals(complete)) return;
        }
    }

    /** Returns false while more bounded pages remain; null/true means ownership was lost or work is complete. */
    private Boolean processPage(NotificationEvent event) {
        if (!events.lockOwnedEvent(event.id(), event.claimToken())) return null;
        if (!events.renew(event.id(), event.claimToken(), leaseSeconds)) return null;
        var notices = jdbc.query("""
                select n.id,n.expires_at,n.legacy_announcement_id is not null legacy_announcement,
                       n.category,e.event_type,e.payload_json,e.broadcast_cursor_user_id,
                       e.broadcast_upper_user_id,e.broadcast_recipient_cursor_id,e.broadcast_fanout_complete
                from notifications n join notification_events e on e.id=n.event_id where e.id=?
                """, (rs, row) -> new Notice(rs.getLong("id"), instant(rs.getTimestamp("expires_at")),
                rs.getBoolean("legacy_announcement"), rs.getString("category"), rs.getString("event_type"),
                rs.getString("payload_json"), rs.getLong("broadcast_cursor_user_id"),
                (Long) rs.getObject("broadcast_upper_user_id"), rs.getLong("broadcast_recipient_cursor_id"),
                rs.getBoolean("broadcast_fanout_complete")), event.id());
        if (notices.isEmpty()) {
            events.markSkipped(event.id(), event.claimToken());
            return true;
        }
        Notice notice = notices.getFirst();
        if (notice.expiresAt() != null && !notice.expiresAt().isAfter(Instant.now())) {
            events.markExpired(event.id(), event.claimToken());
            return true;
        }

        Notice page = materializeAudiencePage(event, notice);
        List<Recipient> recipients = jdbc.query(("""
                select nr.id,nr.user_id,
                    (n.legacy_announcement_id is not null or %s) in_app_enabled,
                    (%s) push_enabled,
                    (%s) email_enabled
                from notification_recipients nr join notifications n on n.id=nr.notification_id
                join notification_events e on e.id=n.event_id
                where nr.notification_id=? and nr.id>? order by nr.id limit ?
                """).formatted(com.bakaroo.bingo.backend.feature.notification.service.NotificationEligibilityPolicy.IN_APP_VISIBILITY_SQL,
                externalAllowedSql("PUSH"), externalAllowedSql("EMAIL")),
                (rs, row) -> new Recipient(rs.getLong(1), rs.getLong(2), rs.getBoolean(3),
                        externalEnabled && rs.getBoolean(4), externalEnabled && rs.getBoolean(5)), notice.id(),
                page.recipientCursor(), pageSize);
        if (!recipients.isEmpty()) {
            insertDeliveries(recipients);
            publishRealtimeAfterCommit(recipients, notice.id());
            long cursor = recipients.getLast().id();
            jdbc.update("""
                    update notification_events set broadcast_recipient_cursor_id=?,
                        broadcast_progress_count=broadcast_progress_count+?
                    where id=? and status='PROCESSING' and claim_token=?
                    """, cursor, recipients.size(), event.id(), event.claimToken());
            boolean isComplete = page.fanoutComplete() && recipients.size() < pageSize;
            if (isComplete) events.markSent(event.id(), event.claimToken());
            return isComplete;
        }
        if (page.fanoutComplete()) {
            events.markSent(event.id(), event.claimToken());
            return true;
        }
        return false;
    }

    private Notice materializeAudiencePage(NotificationEvent event, Notice notice) {
        String audience = stringJson(notice.payloadJson(), "audience");
        if (notice.fanoutComplete()) return notice;
        if (!"ACTIVE_PLAYERS".equals(audience) && !"SESSION_TICKET_HOLDERS".equals(audience)) {
            jdbc.update("update notification_events set broadcast_fanout_complete=1 where id=? and claim_token=?",
                    event.id(), event.claimToken());
            return notice.withFanoutComplete();
        }
        Long upper = notice.upperUserId();
        Long sessionId = "SESSION_TICKET_HOLDERS".equals(audience) ? longJson(notice.payloadJson(), "sessionId") : null;
        if (upper == null) {
            String maxSql = "ACTIVE_PLAYERS".equals(audience)
                    ? "select coalesce(max(u.id),0) from users u join user_roles ur on ur.user_id=u.id where u.status='ACTIVE' and ur.role='PLAYER'"
                    : "select coalesce(max(t.owner_id),0) from bingo_tickets t join users u on u.id=t.owner_id and u.status='ACTIVE' join user_roles ur on ur.user_id=t.owner_id and ur.role='PLAYER' where t.session_id=?";
            upper = "ACTIVE_PLAYERS".equals(audience) ? jdbc.queryForObject(maxSql, Long.class)
                    : jdbc.queryForObject(maxSql, Long.class, sessionId);
            jdbc.update("update notification_events set broadcast_upper_user_id=? where id=? and claim_token=?",
                    upper, event.id(), event.claimToken());
        }
        List<Long> ids = "ACTIVE_PLAYERS".equals(audience)
                ? jdbc.query("""
                    select u.id from users u join user_roles ur on ur.user_id=u.id
                    where ur.role='PLAYER' and u.status='ACTIVE' and u.id>? and u.id<=?
                    order by u.id limit ?
                    """, (rs, row) -> rs.getLong(1), notice.userCursor(), upper, pageSize)
                : jdbc.query("""
                    select distinct t.owner_id from bingo_tickets t
                    join users u on u.id=t.owner_id and u.status='ACTIVE'
                    join user_roles ur on ur.user_id=t.owner_id and ur.role='PLAYER'
                    where t.session_id=? and t.owner_id>? and t.owner_id<=?
                    order by t.owner_id limit ?
                    """, (rs, row) -> rs.getLong(1), sessionId, notice.userCursor(), upper, pageSize);
        if (!ids.isEmpty()) {
            Instant now = Instant.now();
            jdbc.batchUpdate("insert ignore into notification_recipients(notification_id,user_id,created_at) values (?,?,?)",
                    ids.stream().map(userId -> new Object[] {notice.id(), userId, Timestamp.from(now)}).toList());
        }
        long cursor = ids.isEmpty() ? notice.userCursor() : ids.getLast();
        boolean complete = ids.size() < pageSize || cursor >= upper;
        jdbc.update("""
                update notification_events set broadcast_cursor_user_id=?,broadcast_fanout_complete=?
                where id=? and status='PROCESSING' and claim_token=?
                """, cursor, complete, event.id(), event.claimToken());
        return notice.withAudienceProgress(cursor, upper, complete);
    }

    private void insertDeliveries(List<Recipient> recipients) {
        Instant now = Instant.now();
        List<Object[]> inApp = recipients.stream().map(recipient -> new Object[] {recipient.id(),
                recipient.inAppEnabled() ? "SENT" : "SKIPPED", Timestamp.from(now), Timestamp.from(now),
                recipient.inAppEnabled() ? null : "CHANNEL_DISABLED"}).toList();
        jdbc.batchUpdate("""
                insert ignore into notification_deliveries(recipient_id,channel,status,attempt_count,available_at,created_at,last_error_code)
                values (?,'IN_APP',?,0,?,?,?)
                """, inApp);
        jdbc.batchUpdate("""
                insert ignore into notification_deliveries(recipient_id,channel,status,attempt_count,available_at,created_at,last_error_code)
                values (?,'PUSH',?,0,?,?,?)
                """, externalBatch(recipients, "PUSH", now));
        jdbc.batchUpdate("""
                insert ignore into notification_deliveries(recipient_id,channel,status,attempt_count,available_at,created_at,last_error_code)
                values (?,'EMAIL',?,0,?,?,?)
                """, externalBatch(recipients, "EMAIL", now));
    }

    private List<Object[]> externalBatch(List<Recipient> recipients, String channel, Instant now) {
        return recipients.stream().map(recipient -> {
            boolean enabled = "PUSH".equals(channel) ? recipient.pushEnabled() : recipient.emailEnabled();
            return new Object[] {recipient.id(), enabled ? "PENDING" : "SKIPPED", Timestamp.from(now),
                    Timestamp.from(now), enabled ? null : "CHANNEL_DISABLED"};
        }).toList();
    }

    private String externalAllowedSql(String channel) {
        String global = "PUSH".equals(channel)
                ? " and coalesce((select s.push_enabled from player_notification_settings s where s.user_id=nr.user_id),0)=1"
                : "";
        String playerPreference = "PUSH".equals(channel)
                ? "case when e.event_type in ('NEXT_GAME_AVAILABLE','GAME_AVAILABLE','GAME_REGISTRATION_OPENED') "
                    + "then coalesce((select pg.enabled from player_game_reminder_preferences pg where pg.user_id=nr.user_id),0) "
                    + "else coalesce((select p.enabled from notification_preferences p where p.user_id=nr.user_id "
                    + "and p.category=n.category and p.channel='PUSH'),0) end"
                : "coalesce((select p.enabled from notification_preferences p where p.user_id=nr.user_id "
                    + "and p.category=n.category and p.channel='" + channel + "'),0)";
        return "(coalesce((select d.enabled from notification_event_channel_defaults d where d.event_type=e.event_type and d.channel='" + channel + "'),0)="
                + "1 and coalesce((select r.enabled from notification_rules r where r.category=n.category and r.channel='" + channel + "'),0)=1"
                + " and " + playerPreference + "=1" + global + ")";
    }

    private void publishRealtimeAfterCommit(List<Recipient> recipients, long notificationId) {
        if (applicationEvents == null) return;
        Runnable publish = () -> recipients.stream().filter(Recipient::inAppEnabled).forEach(recipient ->
                applicationEvents.publishEvent(new PlayerNotificationRealtimeEvent(recipient.userId(),
                        "NOTIFICATION_CREATED", notificationId)));
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override public void afterCommit() { publish.run(); }
            });
        } else publish.run();
    }

    private String stringJson(String json, String key) {
        return jdbc.query("select json_unquote(json_extract(cast(? as json), ?))", rs -> rs.next() ? rs.getString(1) : null, json, "$." + key);
    }

    private Long longJson(String json, String key) {
        return jdbc.query("select cast(json_unquote(json_extract(cast(? as json), ?)) as unsigned)", rs -> rs.next() ? rs.getLong(1) : null,
                json, "$." + key);
    }

    private static Instant instant(Timestamp value) { return value == null ? null : value.toInstant(); }
    private record Recipient(long id, long userId, boolean inAppEnabled, boolean pushEnabled, boolean emailEnabled) { }
    record Notice(long id, Instant expiresAt, boolean legacyAnnouncement, String category, String eventType,
            String payloadJson, long userCursor, Long upperUserId, long recipientCursor, boolean fanoutComplete) {
        Notice withFanoutComplete() { return new Notice(id, expiresAt, legacyAnnouncement, category, eventType,
                payloadJson, userCursor, upperUserId, recipientCursor, true); }
        Notice withAudienceProgress(long cursor, long upper, boolean complete) { return new Notice(id, expiresAt,
                legacyAnnouncement, category, eventType, payloadJson, cursor, upper, recipientCursor, complete); }
    }
}
