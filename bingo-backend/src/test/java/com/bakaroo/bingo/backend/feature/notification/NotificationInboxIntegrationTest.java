package com.bakaroo.bingo.backend.feature.notification;

import com.bakaroo.bingo.backend.feature.user.entity.UserIdentityType;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.bakaroo.bingo.backend.MySqlIntegrationTest;
import com.bakaroo.bingo.backend.common.exception.NotFoundException;
import com.bakaroo.bingo.backend.feature.notification.dto.NotificationEventRequest;
import com.bakaroo.bingo.backend.feature.notification.dto.TemplatedNotificationEventRequest;
import com.bakaroo.bingo.backend.feature.notification.entity.NotificationCategory;
import com.bakaroo.bingo.backend.feature.notification.entity.NotificationPriority;
import com.bakaroo.bingo.backend.feature.notification.repository.NotificationEventRepository;
import com.bakaroo.bingo.backend.feature.notification.service.NotificationEventService;
import com.bakaroo.bingo.backend.feature.notification.service.NotificationInboxService;
import com.bakaroo.bingo.backend.feature.notification.service.NotificationOutboxWorker;
import com.bakaroo.bingo.backend.feature.notification.service.NotificationEligibilityPolicy;
import com.bakaroo.bingo.backend.feature.notification.entity.NotificationChannel;
import com.bakaroo.bingo.backend.feature.user.entity.AccountStatus;
import com.bakaroo.bingo.backend.feature.user.entity.User;
import com.bakaroo.bingo.backend.feature.user.entity.UserRole;
import com.bakaroo.bingo.backend.feature.user.repository.UserRepository;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.ArrayList;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest
@ActiveProfiles("test")
class NotificationInboxIntegrationTest extends MySqlIntegrationTest {
    @Autowired JdbcTemplate jdbc;
    @Autowired UserRepository users;
    @Autowired NotificationEventService events;
    @Autowired NotificationEventRepository eventRepository;
    @Autowired NotificationInboxService inbox;
    @Autowired NotificationOutboxWorker outboxWorker;
    @Autowired PlatformTransactionManager transactionManager;

    private User first;
    private User second;
    private final List<String> eventKeys = new ArrayList<>();

    @BeforeEach
    void createPlayers() {
        first = createPlayer();
        second = createPlayer();
    }

    @AfterEach
    void removePlayers() {
        jdbc.update("update notification_rules set enabled=1 where channel='IN_APP' and category in ('GAME','ANNOUNCEMENT')");
        jdbc.update("update notification_rules set enabled=1 where category='GAME' and channel='PUSH'");
        for (String key : eventKeys) {
            jdbc.update("delete from notification_events where event_key = ?", key);
        }
        eventKeys.clear();
        if (first != null) jdbc.update("delete from player_announcements where created_by_user_id = ?", first.getId());
        if (second != null) jdbc.update("delete from player_announcements where created_by_user_id = ?", second.getId());
        if (first != null) users.delete(first);
        if (second != null) users.delete(second);
    }

    @Test
    void adminPushDisableAfterEnqueueIsRecheckedAtSendTime() {
        long id = enqueuePushReminder("admin-disabled-queued");
        jdbc.update("update notification_event_channel_defaults set enabled=0 where event_type='GAME_UPCOMING_REMINDER' and channel='PUSH'");
        assertThat(policy().externalNotification(id, first.getId(), NotificationCategory.GAME,
                "GAME_UPCOMING_REMINDER", NotificationChannel.PUSH, true)).isFalse();
        jdbc.update("update notification_event_channel_defaults set enabled=1 where event_type='GAME_UPCOMING_REMINDER' and channel='PUSH'");
    }

    @Test
    void playerOptOutAfterEnqueueIsRecheckedAndPublicOptInCannotOverrideAdminDisable() {
        long id = enqueuePushReminder("player-optout-queued");
        jdbc.update("update player_notification_settings set push_enabled=0 where user_id=?", first.getId());
        assertThat(policy().externalNotification(id, first.getId(), NotificationCategory.GAME,
                "GAME_UPCOMING_REMINDER", NotificationChannel.PUSH, true)).isFalse();

        jdbc.update("update player_notification_settings set push_enabled=1 where user_id=?", first.getId());
        jdbc.update("insert into player_game_reminder_preferences(user_id,enabled,updated_at) values(?,1,current_timestamp(6)) "
                + "on duplicate key update enabled=1,updated_at=current_timestamp(6)", first.getId());
        jdbc.update("update game_reminder_settings set enabled=1,push_enabled=0 where id=1");
        jdbc.update("update notification_event_channel_defaults set enabled=0 where event_type='GAME_UPCOMING_REMINDER' and channel='PUSH'");
        assertThat(policy().external(first.getId(), NotificationCategory.GAME, "GAME_UPCOMING_REMINDER",
                NotificationChannel.PUSH, true)).isFalse();
        jdbc.update("update notification_event_channel_defaults set enabled=1 where event_type='GAME_UPCOMING_REMINDER' and channel='PUSH'");
        jdbc.update("update game_reminder_settings set push_enabled=0 where id=1");
    }

    @Test
    void reminderSendTimeCheckFailsClosedWhenNoCurrentGameScheduleMatches() {
        long id = enqueuePushReminder("missing-reminder-schedule");
        jdbc.update("update game_reminder_settings set enabled=1,push_enabled=1 where id=1");
        assertThat(policy().externalNotification(id, first.getId(), NotificationCategory.GAME,
                "GAME_UPCOMING_REMINDER", NotificationChannel.PUSH, true)).isFalse();
        jdbc.update("update game_reminder_settings set push_enabled=0 where id=1");
    }

    private long enqueuePushReminder(String suffix) {
        String key = suffix + "-" + UUID.randomUUID();
        eventKeys.add(key);
        jdbc.update("insert into notification_event_channel_defaults(event_type,channel,enabled,updated_at) "
                + "values('GAME_UPCOMING_REMINDER','PUSH',1,current_timestamp(6)) "
                + "on duplicate key update enabled=1,updated_at=current_timestamp(6)");
        jdbc.update("insert into notification_rules(category,channel,enabled,updated_at) values('GAME','PUSH',1,current_timestamp(6)) "
                + "on duplicate key update enabled=1,updated_at=current_timestamp(6)");
        jdbc.update("insert into notification_preferences(user_id,category,channel,enabled,updated_at) "
                + "values(?,'GAME','PUSH',1,current_timestamp(6)) on duplicate key update enabled=1,updated_at=current_timestamp(6)", first.getId());
        jdbc.update("insert into player_notification_settings(user_id,push_enabled,updated_at) values(?,1,current_timestamp(6)) "
                + "on duplicate key update push_enabled=1,updated_at=current_timestamp(6)", first.getId());
        return events.enqueue(new NotificationEventRequest(key, "GAME_UPCOMING_REMINDER", NotificationCategory.GAME,
                NotificationPriority.NORMAL, List.of(first.getId()), "Reminder", null, null, "Game reminder", null, null,
                "/games/1", Instant.now().plusSeconds(3600), null));
    }

    private NotificationEligibilityPolicy policy() { return new NotificationEligibilityPolicy(jdbc); }

    @Test
    void rollbackRemovesOutboxEventNotificationAndRecipients() {
        String key = "rollback-" + UUID.randomUUID();
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);

        assertThrows(IllegalStateException.class, () -> transaction.executeWithoutResult(status -> {
            events.enqueue(request(key, List.of(first.getId())));
            throw new IllegalStateException("force rollback");
        }));

        assertThat(count("notification_events", "event_key", key)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from notifications n join notification_events e on e.id = n.event_id where e.event_key = ?",
                Integer.class, key)).isZero();
    }

    @Test
    void eventAndRecipientAreUniqueAndOnlyVisibleToTheirOwners() {
        String key = "unique-" + UUID.randomUUID();
        long notificationId = events.enqueue(request(key, List.of(first.getId(), first.getId())));
        long replayId = events.enqueue(request(key, List.of(second.getId())));

        assertThat(replayId).isEqualTo(notificationId);
        assertThat(jdbc.queryForObject("select count(*) from notification_recipients where notification_id = ?",
                Integer.class, notificationId)).isEqualTo(1);
        assertThat(inbox.list(first.getId(), 0, 20, NotificationCategory.GAME, null, null, null, "en")
                .content()).anyMatch(item -> item.id() == notificationId);
        assertThrows(NotFoundException.class, () -> inbox.get(second.getId(), notificationId, "en"));
    }

    @Test
    void committedEventsAreClaimedAndDispatchedAndReadIsIndependentAndIdempotent() {
        String key = "dispatch-" + UUID.randomUUID();
        long notificationId = events.enqueue(request(key, List.of(first.getId())));
        jdbc.update("update notification_events set available_at = ? where event_key = ?",
                java.sql.Timestamp.from(Instant.parse("2000-01-01T00:00:00Z")), key);

        var claimed = eventRepository.claim(10, 6, 60);
        var event = claimed.stream().filter(row -> row.eventKey().equals(key)).findFirst().orElseThrow();
        assertThat(eventRepository.claim(10, 6, 60)).noneMatch(row -> row.eventKey().equals(key));
        outboxWorker.dispatch(event);

        assertThat(jdbc.queryForObject("select status from notification_events where event_key = ?", String.class, key))
                .isEqualTo("SENT");
        assertThat(jdbc.queryForObject("select status from notification_deliveries d join notification_recipients r on r.id=d.recipient_id where r.notification_id=? and d.channel='IN_APP'",
                String.class, notificationId)).isEqualTo("SENT");
        long unreadBefore = inbox.unreadCount(first.getId()).unreadCount();
        assertThat(unreadBefore).isGreaterThanOrEqualTo(1);
        assertThat(inbox.markRead(first.getId(), notificationId, "en").read()).isTrue();
        assertThat(inbox.markRead(first.getId(), notificationId, "en").read()).isTrue();
        assertThat(inbox.unreadCount(first.getId()).unreadCount()).isEqualTo(unreadBefore - 1);
    }

    @Test
    void existingAnnouncementAndReadHistoryAppearOnceInUnifiedInbox() {
        Instant now = Instant.now();
        jdbc.update("""
                insert into player_announcements(title_en, title_am, body_en, body_am, published,
                    created_by_user_id, updated_by_user_id, created_at, updated_at)
                values ('Legacy title', 'የቀድሞ', 'Legacy body', 'የቀድሞ ጽሑፍ', true, ?, ?, ?, ?)
                """, first.getId(), first.getId(), java.sql.Timestamp.from(now), java.sql.Timestamp.from(now));
        Long announcementId = jdbc.queryForObject("select max(id) from player_announcements where created_by_user_id = ?",
                Long.class, first.getId());
        jdbc.update("insert into player_announcement_reads(announcement_id, user_id, read_at) values (?, ?, ?)",
                announcementId, first.getId(), java.sql.Timestamp.from(now));

        jdbc.update("update notification_rules set enabled=0 where category='ANNOUNCEMENT' and channel='IN_APP'");
        var before = inbox.list(first.getId(), 0, 20, NotificationCategory.ANNOUNCEMENT, null, null, null, "am");
        var after = inbox.list(first.getId(), 0, 20, NotificationCategory.ANNOUNCEMENT, null, null, null, "am");

        var legacy = before.content().stream().filter(item -> item.title().equals("የቀድሞ")).findFirst().orElseThrow();
        assertThat(before.content()).filteredOn(item -> item.title().equals("የቀድሞ")).hasSize(1);
        assertThat(legacy.read()).isTrue();
        assertThat(after.content()).hasSize(before.content().size());
        assertThat(jdbc.queryForObject("select count(*) from notification_recipients r join notifications n on n.id=r.notification_id where n.legacy_announcement_id=? and r.user_id=?",
                Integer.class, announcementId, first.getId())).isEqualTo(1);
        long archivedId = before.content().stream().filter(item -> item.title().equals("የቀድሞ"))
                .findFirst().orElseThrow().id();
        jdbc.update("delete from player_announcements where id=?", announcementId);
        assertThat(inbox.get(first.getId(), archivedId, "am").title()).isEqualTo("የቀድሞ");
        jdbc.update("update notification_rules set enabled=1 where category='ANNOUNCEMENT' and channel='IN_APP'");
    }

    @Test
    void outboxRetainsOptionalRecordButSkipsDisabledInAppPublication() {
        String key = "in-app-disabled-" + UUID.randomUUID();
        long notificationId = events.enqueue(request(key, List.of(first.getId())));
        jdbc.update("update notification_rules set enabled=0 where category='GAME' and channel='IN_APP'");
        jdbc.update("update notification_events set available_at=? where event_key=?",
                java.sql.Timestamp.from(Instant.parse("2000-01-01T00:00:00Z")), key);
        try {
            var event = eventRepository.claim(10, 6, 60).stream()
                    .filter(row -> row.eventKey().equals(key)).findFirst().orElseThrow();
            outboxWorker.dispatch(event);
            assertThat(jdbc.queryForObject("select status from notification_deliveries d join notification_recipients r on r.id=d.recipient_id where r.notification_id=? and d.channel='IN_APP'",
                    String.class, notificationId)).isEqualTo("SKIPPED");
            assertThat(jdbc.queryForObject("select count(*) from notifications where id=?", Integer.class, notificationId)).isEqualTo(1);
            assertThat(inbox.list(first.getId(), 0, 50, null, null, null, null, "en").content())
                    .noneMatch(item -> item.id() == notificationId);
        } finally {
            jdbc.update("update notification_rules set enabled=1 where category='GAME' and channel='IN_APP'");
        }
    }

    @Test
    void optionalVisibilityUsesCurrentAdminAndPlayerRulesAcrossInboxOperationsButKeepsDurableHistory() {
        String optionalKey = "eligibility-optional-" + UUID.randomUUID();
        String durableKey = "eligibility-durable-" + UUID.randomUUID();
        long optionalId = events.enqueue(request(optionalKey, List.of(first.getId())));
        eventKeys.add(optionalKey);
        var durableRequest = new NotificationEventRequest(durableKey, "TEST_EVENT", NotificationCategory.DEPOSIT,
                NotificationPriority.NORMAL, List.of(first.getId()), "Deposit history", null, null,
                "Durable financial history", null, null, "/wallet", null, null);
        long durableId = events.enqueue(durableRequest);
        eventKeys.add(durableKey);

        jdbc.update("update notification_rules set enabled=0 where category='GAME' and channel='IN_APP'");
        var hiddenByAdmin = inbox.list(first.getId(), 0, 50, null, null, null, null, "en");
        assertThat(hiddenByAdmin.content()).noneMatch(item -> item.id() == optionalId);
        assertThat(inbox.unreadCount(first.getId()).unreadCount()).isEqualTo(1);
        assertThrows(NotFoundException.class, () -> inbox.get(first.getId(), optionalId, "en"));
        assertThrows(NotFoundException.class, () -> inbox.markRead(first.getId(), optionalId, "en"));
        assertThat(hiddenByAdmin.content()).anyMatch(item -> item.id() == durableId);

        jdbc.update("update notification_rules set enabled=1 where category='GAME' and channel='IN_APP'");
        jdbc.update("insert into notification_preferences(user_id,category,channel,enabled,updated_at) values(?, 'GAME','IN_APP',0,current_timestamp(6))",
                first.getId());
        var hiddenByPlayer = inbox.list(first.getId(), 0, 50, null, null, null, null, "en");
        assertThat(hiddenByPlayer.content()).noneMatch(item -> item.id() == optionalId);
        assertThat(hiddenByPlayer.content()).anyMatch(item -> item.id() == durableId);
        assertThat(inbox.unreadCount(first.getId()).unreadCount()).isEqualTo(1);

        jdbc.update("update notification_preferences set enabled=1 where user_id=? and category='GAME' and channel='IN_APP'",
                first.getId());
        assertThat(inbox.markRead(first.getId(), optionalId, "en").read()).isTrue();
        assertThat(inbox.unreadCount(first.getId()).unreadCount()).isEqualTo(1);
        jdbc.update("update notification_rules set enabled=1 where category='GAME' and channel='IN_APP'");
    }

    @Test
    void templatedEventStoresUnicodeLocalizedAndSafePushSnapshots() {
        String key = "template-" + UUID.randomUUID();
        eventKeys.add(key);
        long id = events.enqueueTemplated(new TemplatedNotificationEventRequest(key, "DEPOSIT_APPROVED",
                NotificationCategory.DEPOSIT, NotificationPriority.HIGH, List.of(first.getId()), "/wallet", null,
                java.util.Map.of("amount", "500", "currency", "ETB")));

        assertThat(jdbc.queryForObject("select body_en from notifications where id = ?", String.class, id))
                .isEqualTo("Your deposit of 500 ETB has been approved.");
        assertThat(jdbc.queryForObject("select body_am from notifications where id = ?", String.class, id))
                .contains("500 ETB");
        assertThat(jdbc.queryForObject("select body_ti from notifications where id = ?", String.class, id))
                .contains("500 ETB");
        assertThat(jdbc.queryForObject("select push_body_en from notifications where id = ?", String.class, id))
                .isEqualTo("Your deposit status has been updated.");
        assertThat(jdbc.queryForObject("select push_body_am from notifications where id = ?", String.class, id))
                .doesNotContain("500");
    }

    private User createPlayer() {
        return users.save(User.create("2519" + UUID.randomUUID().toString().replace("-", "").substring(0, 9),
                "Notification test", "test-hash", AccountStatus.ACTIVE, UserIdentityType.PLAYER,
                Set.of(UserRole.PLAYER), Instant.now()));
    }

    private NotificationEventRequest request(String key, List<Long> recipients) {
        eventKeys.add(key);
        return new NotificationEventRequest(key, "TEST_EVENT", NotificationCategory.GAME,
                NotificationPriority.NORMAL, recipients, "Game notice", null, null,
                "A game notice", null, null, "/games", null, null);
    }

    private int count(String table, String column, String value) {
        return jdbc.queryForObject("select count(*) from " + table + " where " + column + " = ?",
                Integer.class, value);
    }
}
