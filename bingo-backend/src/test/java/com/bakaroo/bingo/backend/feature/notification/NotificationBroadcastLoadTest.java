package com.bakaroo.bingo.backend.feature.notification;

import static org.assertj.core.api.Assertions.assertThat;

import com.bakaroo.bingo.backend.MySqlIntegrationTest;
import com.bakaroo.bingo.backend.feature.notification.entity.NotificationCategory;
import com.bakaroo.bingo.backend.feature.notification.entity.NotificationChannel;
import com.bakaroo.bingo.backend.feature.notification.entity.NotificationDelivery;
import com.bakaroo.bingo.backend.feature.notification.entity.NotificationDeliveryStatus;
import com.bakaroo.bingo.backend.feature.notification.entity.NotificationEvent;
import com.bakaroo.bingo.backend.feature.notification.entity.NotificationEventStatus;
import com.bakaroo.bingo.backend.feature.notification.entity.NotificationPriority;
import com.bakaroo.bingo.backend.feature.notification.repository.NotificationEventRepository;
import com.bakaroo.bingo.backend.feature.notification.service.GameReminderScheduler;
import com.bakaroo.bingo.backend.feature.notification.service.NotificationDeliverySender;
import com.bakaroo.bingo.backend.feature.notification.service.NotificationDeliveryWorker;
import com.bakaroo.bingo.backend.feature.notification.service.NotificationOutboxWorker;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

/** Opt-in load harness. It uses the isolated disposable MySQL database guarded by MySqlIntegrationTest. */
@SpringBootTest
@ActiveProfiles("test")
class NotificationBroadcastLoadTest extends MySqlIntegrationTest {
    @Autowired JdbcTemplate jdbc;
    @Autowired NotificationEventRepository events;
    @Autowired NotificationOutboxWorker outbox;
    @Autowired NotificationDeliveryWorker deliveries;
    @Autowired GameReminderScheduler gameReminderScheduler;
    private final List<Fixture> fixtures = new ArrayList<>();

    @AfterEach
    void cleanupRemainingFixtures() { fixtures.forEach(this::cleanup); }

    @Test
    void measuresSyntheticBroadcastsAtOneTenAndFiftyThousandPlayers() throws Exception {
        Assumptions.assumeTrue("true".equalsIgnoreCase(System.getenv("BINGO_NOTIFICATION_PERF_TESTS")),
                "Set BINGO_NOTIFICATION_PERF_TESTS=true to run destructive synthetic load tests against the isolated MySQL catalog");
        for (int players : List.of(1_000, 10_000, 50_000)) runDataset(players);
    }

    private void runDataset(int playerCount) throws Exception {
        long firstId = jdbc.queryForObject("select coalesce(max(id),0)+1 from users", Long.class);
        String key = "notification-perf-" + playerCount + "-" + UUID.randomUUID();
        Instant now = Instant.now();
        createPlayers(firstId, playerCount, now);
        Fixture fixture = createBroadcast(key, firstId, playerCount, now);
        fixtures.add(fixture);

        FakePushProvider provider = new FakePushProvider();
        NotificationDeliveryWorker deliveryWorker = new NotificationDeliveryWorker(jdbc, List.of(provider), true, 3, 60);
        Runtime.getRuntime().gc();
        long memoryBefore = usedMemory();
        long selectBefore = mysqlStatus("Com_select");
        long insertBefore = mysqlStatus("Com_insert");
        long updateBefore = mysqlStatus("Com_update");
        long rowsBefore = mysqlStatus("Innodb_rows_inserted");
        long threadsBefore = mysqlStatus("Threads_running");
        long started = System.nanoTime();

        CompletableFuture<Void> fanout = CompletableFuture.runAsync(() -> outbox.dispatch(fixture.claim()));
        long deadline = System.nanoTime() + TimeUnit.MINUTES.toNanos(30);
        while (!fanout.isDone() && System.nanoTime() < deadline) {
            Long progress = jdbc.queryForObject("select broadcast_progress_count from notification_events where event_key=?", Long.class, key);
            if (progress != null && progress > 0) {
                long schedulerStarted = System.nanoTime();
                gameReminderScheduler.materialize();
                fixture.schedulerProbeNanos = System.nanoTime() - schedulerStarted;
                break;
            }
            Thread.sleep(20);
        }
        fanout.get(30, TimeUnit.MINUTES);
        long fanoutNanos = System.nanoTime() - started;
        Long notificationId = jdbc.queryForObject("select id from notifications where event_id=?", Long.class, fixture.eventId());
        long pendingPush = jdbc.queryForObject("select count(*) from notification_deliveries d join notification_recipients r on r.id=d.recipient_id where r.notification_id=? and d.channel='PUSH' and d.status='PENDING'", Long.class, notificationId);
        long allPendingPush = jdbc.queryForObject("select count(*) from notification_deliveries where channel='PUSH' and status='PENDING'", Long.class);
        assertThat(allPendingPush).isEqualTo(pendingPush);
        while (true) {
            List<NotificationDelivery> page = deliveryWorker.claim(200, 60);
            if (page.isEmpty()) break;
            for (NotificationDelivery delivery : page) deliveryWorker.deliver(delivery);
        }
        long elapsedNanos = System.nanoTime() - started;
        long memoryAfter = usedMemory();
        long selects = mysqlStatus("Com_select") - selectBefore;
        long inserts = mysqlStatus("Com_insert") - insertBefore;
        long updates = mysqlStatus("Com_update") - updateBefore;
        long rowsInserted = mysqlStatus("Innodb_rows_inserted") - rowsBefore;
        long threadsAfter = mysqlStatus("Threads_running");
        long broadcastProgress = jdbc.queryForObject("select broadcast_progress_count from notification_events where id=?", Long.class, fixture.eventId());

        assertThat(broadcastProgress).isGreaterThanOrEqualTo(playerCount);
        assertThat(pendingPush).isEqualTo(playerCount);
        assertThat(provider.sent.get()).isEqualTo(playerCount);
        System.out.printf("NOTIFICATION_PERF players=%d fanout_seconds=%.3f total_seconds=%.3f query_selects=%d query_inserts=%d query_updates=%d mysql_rows_inserted=%d threads_running_before=%d threads_running_after=%d heap_delta_mb=%.2f scheduler_probe_ms=%.3f push_sent=%d%n",
                playerCount, fanoutNanos / 1e9, elapsedNanos / 1e9, selects, inserts, updates, rowsInserted,
                threadsBefore, threadsAfter, (memoryAfter - memoryBefore) / 1048576d,
                fixture.schedulerProbeNanos / 1e6, provider.sent.get());
        cleanup(fixture);
        fixtures.remove(fixture);
    }

    private void createPlayers(long firstId, int count, Instant now) {
        List<Object[]> users = new ArrayList<>(500);
        List<Object[]> roles = new ArrayList<>(500);
        for (int index = 0; index < count; index++) {
            long id = firstId + index;
            users.add(new Object[] {id, referralCode(id), "Synthetic perf player " + id, "perf-test-hash",
                    "ACTIVE", Timestamp.from(now), Timestamp.from(now)});
            roles.add(new Object[] {id, "PLAYER"});
            if (users.size() == 500 || index == count - 1) {
                jdbc.batchUpdate("insert into users(id,referral_code,display_name,password_hash,status,created_at,updated_at) values (?,?,?,?,?,?,?)", users);
                jdbc.batchUpdate("insert into user_roles(user_id,role) values (?,?)", roles);
                users.clear(); roles.clear();
            }
        }
        jdbc.update("insert into player_notification_settings(user_id,push_enabled,timezone,quiet_hours_enabled,frequency_limit_hours,updated_at) select id,1,'UTC',0,0,? from users where id between ? and ?",
                Timestamp.from(now), firstId, firstId + count - 1);
        jdbc.update("insert into notification_preferences(user_id,category,channel,enabled,updated_at) select id,'ANNOUNCEMENT','PUSH',1,? from users where id between ? and ?",
                Timestamp.from(now), firstId, firstId + count - 1);
    }

    private Fixture createBroadcast(String key, long firstId, int count, Instant now) {
        Boolean previousPushRule=jdbc.query("select enabled from notification_rules where category='ANNOUNCEMENT' and channel='PUSH'",
                rs->rs.next()?rs.getBoolean(1):null);
        jdbc.update("insert into notification_event_channel_defaults(event_type,channel,enabled,updated_at) values ('PERFORMANCE_BROADCAST','PUSH',1,?) on duplicate key update enabled=1", Timestamp.from(now));
        jdbc.update("insert into notification_rules(category,channel,enabled,updated_at) values ('ANNOUNCEMENT','PUSH',1,?) on duplicate key update enabled=1", Timestamp.from(now));
        long id = events.insert(key, "PERFORMANCE_BROADCAST", NotificationCategory.ANNOUNCEMENT,
                NotificationPriority.NORMAL, "{\"audience\":\"ACTIVE_PLAYERS\"}", now);
        jdbc.update("insert into notifications(event_id,category,priority,title_en,body_en,created_at) values (?,'ANNOUNCEMENT','NORMAL','Performance test','Synthetic load test',?)",
                id, Timestamp.from(now));
        String claimToken = UUID.randomUUID().toString();
        jdbc.update("update notification_events set status='PROCESSING',claim_token=?,claim_generation=claim_generation+1,locked_by='notification-load-test',locked_until=date_add(current_timestamp(6),interval 3600 second),processing_claim_count=1,available_at=? where id=?",
                claimToken, Timestamp.from(now), id);
        String eventKey = key;
        return new Fixture(id, firstId, count, eventKey, claimToken, now, previousPushRule);
    }

    private void cleanup(Fixture fixture) {
        jdbc.update("delete from notification_events where id=?", fixture.eventId());
        jdbc.update("delete from notification_preferences where user_id between ? and ?", fixture.firstId(), fixture.firstId() + fixture.count() - 1);
        jdbc.update("delete from player_notification_settings where user_id between ? and ?", fixture.firstId(), fixture.firstId() + fixture.count() - 1);
        jdbc.update("delete from users where id between ? and ?", fixture.firstId(), fixture.firstId() + fixture.count() - 1);
        jdbc.update("delete from notification_event_channel_defaults where event_type='PERFORMANCE_BROADCAST' and channel='PUSH'");
        if(fixture.previousPushRule()==null) jdbc.update("delete from notification_rules where category='ANNOUNCEMENT' and channel='PUSH'");
        else jdbc.update("update notification_rules set enabled=? where category='ANNOUNCEMENT' and channel='PUSH'",fixture.previousPushRule());
    }

    private long mysqlStatus(String name) {
        return jdbc.query("show global status like '"+name+"'", rs -> rs.next() ? Long.parseLong(rs.getString("Value")) : 0L);
    }
    private long usedMemory() { Runtime runtime = Runtime.getRuntime(); return runtime.totalMemory() - runtime.freeMemory(); }
    private static String referralCode(long id) {
        String value = Long.toString(id, 36).toUpperCase(java.util.Locale.ROOT);
        return "0".repeat(Math.max(0, 6 - value.length())) + value;
    }

    private static final class Fixture {
        private final long eventId;
        private final long firstId;
        private final int count;
        private final String key;
        private final String token;
        private final Instant now;
        private final Boolean previousPushRule;
        private long schedulerProbeNanos;
        Fixture(long eventId, long firstId, int count, String key, String token, Instant now, Boolean previousPushRule) {
            this.eventId=eventId; this.firstId=firstId; this.count=count; this.key=key; this.token=token; this.now=now;
            this.previousPushRule=previousPushRule;
        }
        long eventId() { return eventId; }
        long firstId() { return firstId; }
        int count() { return count; }
        Boolean previousPushRule() { return previousPushRule; }
        NotificationEvent claim() { return new NotificationEvent(eventId, key, "PERFORMANCE_BROADCAST",
                NotificationCategory.ANNOUNCEMENT, NotificationPriority.NORMAL, NotificationEventStatus.PROCESSING,
                1, now, now, token); }
    }
    private static final class FakePushProvider implements NotificationDeliverySender {
        final AtomicLong sent = new AtomicLong();
        @Override public NotificationChannel channel() { return NotificationChannel.PUSH; }
        @Override public void send(long notificationId, long recipientUserId) { sent.incrementAndGet(); }
    }
}
