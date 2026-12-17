package com.bakaroo.bingo.backend.feature.notification;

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

        var before = inbox.list(first.getId(), 0, 20, NotificationCategory.ANNOUNCEMENT, null, null, null, "am");
        var after = inbox.list(first.getId(), 0, 20, NotificationCategory.ANNOUNCEMENT, null, null, null, "am");

        var legacy = before.content().stream().filter(item -> item.title().equals("የቀድሞ")).findFirst().orElseThrow();
        assertThat(before.content()).filteredOn(item -> item.title().equals("የቀድሞ")).hasSize(1);
        assertThat(legacy.read()).isTrue();
        assertThat(after.content()).hasSize(before.content().size());
        assertThat(jdbc.queryForObject("select count(*) from notification_recipients r join notifications n on n.id=r.notification_id where n.legacy_announcement_id=? and r.user_id=?",
                Integer.class, announcementId, first.getId())).isEqualTo(1);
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
                "Notification test", "test-hash", AccountStatus.ACTIVE, Set.of(UserRole.PLAYER), Instant.now()));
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
