package com.bakaroo.bingo.backend.feature.notification;

import com.bakaroo.bingo.backend.feature.user.entity.UserIdentityType;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.bakaroo.bingo.backend.MySqlIntegrationTest;
import com.bakaroo.bingo.backend.feature.notification.dto.NotificationEventRequest;
import com.bakaroo.bingo.backend.feature.notification.entity.NotificationCategory;
import com.bakaroo.bingo.backend.feature.notification.entity.NotificationChannel;
import com.bakaroo.bingo.backend.feature.notification.entity.NotificationPriority;
import com.bakaroo.bingo.backend.feature.notification.entity.NotificationDelivery;
import com.bakaroo.bingo.backend.feature.notification.repository.NotificationEventRepository;
import com.bakaroo.bingo.backend.feature.notification.service.NotificationDeliverySender;
import com.bakaroo.bingo.backend.feature.notification.service.NotificationDeliveryWorker;
import com.bakaroo.bingo.backend.feature.notification.service.NotificationEventService;
import com.bakaroo.bingo.backend.feature.notification.service.NotificationOutboxWorker;
import com.bakaroo.bingo.backend.feature.notification.service.TransientNotificationDeliveryException;
import com.bakaroo.bingo.backend.feature.user.entity.AccountStatus;
import com.bakaroo.bingo.backend.feature.user.entity.User;
import com.bakaroo.bingo.backend.feature.user.entity.UserRole;
import com.bakaroo.bingo.backend.feature.user.repository.UserRepository;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest
@ActiveProfiles("test")
class NotificationLeaseFencingIntegrationTest extends MySqlIntegrationTest {
    @Autowired JdbcTemplate jdbc;
    @Autowired NotificationEventRepository events;
    @Autowired NotificationEventService eventService;
    @Autowired NotificationOutboxWorker outbox;
    @Autowired UserRepository users;
    private User player;
    private final List<String> eventKeys = new java.util.concurrent.CopyOnWriteArrayList<>();

    @BeforeEach
    void createPlayer() {
        player = users.save(User.create("2519" + UUID.randomUUID().toString().replace("-", "").substring(0, 9),
                "Lease test", "test-hash", AccountStatus.ACTIVE, UserIdentityType.PLAYER,
                Set.of(UserRole.PLAYER), Instant.now()));
    }

    @AfterEach
    void cleanup() {
        for (String key : eventKeys) jdbc.update("delete from notification_events where event_key=?", key);
        jdbc.update("update notification_rules set enabled=0 where category='GAME' and channel='PUSH'");
        jdbc.update("update notification_rules set enabled=0 where category='ANNOUNCEMENT' and channel='PUSH'");
        jdbc.update("delete from notification_event_channel_defaults where event_type='TEST_EVENT' and channel='PUSH'");
        if (player != null) users.delete(player);
    }

    @Test
    void twoWorkersCannotClaimTheSameLiveEvent() throws Exception {
        long id = createEvent("compete");
        try (var pool = Executors.newFixedThreadPool(2)) {
            var gate = new CountDownLatch(1);
            var first = pool.submit(() -> { gate.await(); return events.claim(1, 6, 60); });
            var second = pool.submit(() -> { gate.await(); return events.claim(1, 6, 60); });
            gate.countDown();
            var a = first.get(10, TimeUnit.SECONDS);
            var b = second.get(10, TimeUnit.SECONDS);
            var claims = java.util.stream.Stream.concat(a.stream(), b.stream()).filter(e -> e.id() == id).toList();
            assertThat(claims).hasSize(1);
            assertThat(claims.getFirst().claimToken()).isNotBlank();
        }
    }

    @Test
    void expirationFencesOldCompletionAndRetryAndAllowsCrashRecovery() {
        long id = createEvent("expired");
        var oldClaim = events.claim(1, 6, 60).stream().filter(e -> e.id() == id).findFirst().orElseThrow();
        jdbc.update("update notification_events set locked_until=? where id=?",
                Timestamp.from(Instant.parse("2000-01-01T00:00:00Z")), id);

        var recovered = events.claim(1, 6, 60).stream().filter(e -> e.id() == id).findFirst().orElseThrow();

        assertThat(recovered.claimToken()).isNotEqualTo(oldClaim.claimToken());
        assertThat(jdbc.queryForObject("select claim_generation from notification_events where id=?", Long.class, id))
                .isEqualTo(2L);
        assertThat(events.markSent(id, oldClaim.claimToken())).isFalse();
        assertThat(events.markFailure(id, oldClaim.claimToken(), oldClaim.attemptCount(), 6, "STALE_RETRY")).isFalse();
        assertThat(events.markSent(id, recovered.claimToken())).isTrue();
        assertThat(jdbc.queryForObject("select status from notification_events where id=?", String.class, id)).isEqualTo("SENT");
    }

    @Test
    void duplicateOutboxTaskAfterReclaimDoesNotDuplicateRecipientOrDelivery() {
        String key = key("duplicate");
        long notificationId = eventService.enqueue(request(key));
        due(key);
        var stale = events.claim(1, 6, 60).stream().filter(e -> e.eventKey().equals(key)).findFirst().orElseThrow();
        jdbc.update("update notification_events set locked_until=? where id=?",
                Timestamp.from(Instant.parse("2000-01-01T00:00:00Z")), stale.id());
        var current = events.claim(1, 6, 60).stream().filter(e -> e.id() == stale.id()).findFirst().orElseThrow();

        outbox.dispatch(stale);
        outbox.dispatch(current);

        assertThat(jdbc.queryForObject("select count(*) from notification_recipients where notification_id=?", Integer.class, notificationId))
                .isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from notification_deliveries d join notification_recipients r on r.id=d.recipient_id where r.notification_id=?", Integer.class, notificationId))
                .isEqualTo(3);
        assertThat(jdbc.queryForObject("select status from notification_events where id=?", String.class, stale.id())).isEqualTo("SENT");
    }

    @Test
    void providerTimeoutCanRetryAfterRecoveryAndMayRepresentAnAmbiguousAcceptance() {
        var seeded = seedPushDelivery("provider-timeout");

        NotificationDeliverySender sender = mock(NotificationDeliverySender.class);
        when(sender.channel()).thenReturn(NotificationChannel.PUSH);
        when(sender.isAvailable()).thenReturn(true);
        org.mockito.Mockito.doAnswer(invocation -> {
            invocation.<Runnable>getArgument(2).run();
            throw new TransientNotificationDeliveryException("FCM_TIMEOUT");
        }).doAnswer(invocation -> { invocation.<Runnable>getArgument(2).run(); return null; })
                .when(sender).send(eq(seeded.notificationId()), eq(player.getId()), org.mockito.ArgumentMatchers.any(Runnable.class));
        // The delivery sender receives notification and user IDs.
        var deliveryWorker = new NotificationDeliveryWorker(jdbc, List.of(sender), true, 6, 60);
        var first = claimDelivery(deliveryWorker, seeded.deliveryId());
        deliveryWorker.deliver(first);
        Long deliveryId = seeded.deliveryId();
        assertThat(jdbc.queryForObject("select status from notification_deliveries where id=?", String.class, deliveryId)).isEqualTo("RETRYING");
        assertThat(jdbc.queryForObject("select provider_attempt_count from notification_deliveries where id=?", Integer.class, deliveryId)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select provider_failure_count from notification_deliveries where id=?", Integer.class, deliveryId)).isEqualTo(1);

        jdbc.update("update notification_deliveries set available_at=? where id=?",
                Timestamp.from(Instant.parse("2000-01-01T00:00:00Z")), deliveryId);
        var recovered = deliveryWorker.claim(1, 60).stream().filter(d -> d.id() == deliveryId).findFirst().orElseThrow();
        deliveryWorker.deliver(recovered);
        assertThat(jdbc.queryForObject("select status from notification_deliveries where id=?", String.class, deliveryId)).isEqualTo("SENT");
    }

    @Test
    void staleDeliveryCompletionCannotOverwriteANewerLease() {
        var seeded = seedPushDelivery("stale-completion");
        var workerReference = new java.util.concurrent.atomic.AtomicReference<NotificationDeliveryWorker>();
        NotificationDelivery[] newer = new NotificationDelivery[1];
        NotificationDeliverySender sender = mock(NotificationDeliverySender.class);
        when(sender.channel()).thenReturn(NotificationChannel.PUSH);
        when(sender.isAvailable()).thenReturn(true);
        var worker = new NotificationDeliveryWorker(jdbc, List.of(sender), true, 6, 60);
        workerReference.set(worker);
        NotificationDelivery oldClaim = claimDelivery(worker, seeded.deliveryId());
        org.mockito.Mockito.doAnswer(invocation -> {
            invocation.<Runnable>getArgument(2).run();
            jdbc.update("update notification_deliveries set locked_until=? where id=?",
                    Timestamp.from(Instant.parse("2000-01-01T00:00:00Z")), seeded.deliveryId());
            newer[0] = workerReference.get().claim(1, 60).stream()
                    .filter(d -> d.id() == seeded.deliveryId()).findFirst().orElseThrow();
            return null;
        }).when(sender).send(eq(seeded.notificationId()), eq(player.getId()), org.mockito.ArgumentMatchers.any(Runnable.class));
        worker.deliver(oldClaim);

        assertThat(newer[0]).isNotNull();
        assertThat(jdbc.queryForObject("select claim_token from notification_deliveries where id=?", String.class,
                seeded.deliveryId())).isEqualTo(newer[0].claimToken());
        assertThat(jdbc.queryForObject("select status from notification_deliveries where id=?", String.class,
                seeded.deliveryId())).isEqualTo("PROCESSING");
    }

    @Test
    void staleDeliveryRetryCannotReleaseANewerLease() {
        var seeded = seedPushDelivery("stale-retry");
        NotificationDelivery[] newer = new NotificationDelivery[1];
        NotificationDeliverySender sender = mock(NotificationDeliverySender.class);
        when(sender.channel()).thenReturn(NotificationChannel.PUSH);
        when(sender.isAvailable()).thenReturn(true);
        var workerWithSender = new NotificationDeliveryWorker(jdbc, List.of(sender), true, 6, 60);
        NotificationDelivery oldClaim = claimDelivery(workerWithSender, seeded.deliveryId());
        org.mockito.Mockito.doAnswer(invocation -> {
            invocation.<Runnable>getArgument(2).run();
            jdbc.update("update notification_deliveries set locked_until=? where id=?",
                    Timestamp.from(Instant.parse("2000-01-01T00:00:00Z")), seeded.deliveryId());
            newer[0] = workerWithSender.claim(1, 60).stream().filter(d -> d.id() == seeded.deliveryId()).findFirst().orElseThrow();
            throw new TransientNotificationDeliveryException("PROVIDER_TIMEOUT");
        }).when(sender).send(eq(seeded.notificationId()), eq(player.getId()), org.mockito.ArgumentMatchers.any(Runnable.class));
        workerWithSender.deliver(oldClaim);

        assertThat(newer[0]).isNotNull();
        assertThat(jdbc.queryForObject("select claim_token from notification_deliveries where id=?", String.class,
                seeded.deliveryId())).isEqualTo(newer[0].claimToken());
        assertThat(jdbc.queryForObject("select status from notification_deliveries where id=?", String.class,
                seeded.deliveryId())).isEqualTo("PROCESSING");
    }

    @Test
    void executorRejectionDefersWithoutConsumingProviderBudget() {
        var seeded = seedPushDelivery("executor-rejected");
        NotificationDeliverySender sender = mock(NotificationDeliverySender.class);
        when(sender.channel()).thenReturn(NotificationChannel.PUSH);
        when(sender.isAvailable()).thenReturn(true);
        org.mockito.Mockito.doThrow(new TransientNotificationDeliveryException("FCM_CAPACITY"))
                .when(sender).send(eq(seeded.notificationId()), eq(player.getId()), org.mockito.ArgumentMatchers.any(Runnable.class));

        new NotificationDeliveryWorker(jdbc, List.of(sender), true, 2, 60).deliver(claimDelivery(
                new NotificationDeliveryWorker(jdbc, List.of(sender), true, 2, 60), seeded.deliveryId()));

        assertThat(jdbc.queryForObject("select status from notification_deliveries where id=?", String.class, seeded.deliveryId()))
                .isEqualTo("DEFERRED");
        assertThat(jdbc.queryForObject("select provider_attempt_count from notification_deliveries where id=?", Integer.class,
                seeded.deliveryId())).isZero();
        assertThat(jdbc.queryForObject("select provider_failure_count from notification_deliveries where id=?", Integer.class,
                seeded.deliveryId())).isZero();
    }

    @Test
    void restartedWorkerRecoversAnAbandonedProcessingDelivery() {
        var seeded = seedPushDelivery("worker-restart");
        NotificationDeliveryWorker beforeRestart = new NotificationDeliveryWorker(jdbc, List.of(), true, 2, 60);
        NotificationDelivery abandoned = claimDelivery(beforeRestart, seeded.deliveryId());
        jdbc.update("update notification_deliveries set locked_until=? where id=?",
                Timestamp.from(Instant.parse("2000-01-01T00:00:00Z")), seeded.deliveryId());

        NotificationDeliveryWorker afterRestart = new NotificationDeliveryWorker(jdbc, List.of(), true, 2, 60);
        NotificationDelivery recovered = claimDelivery(afterRestart, seeded.deliveryId());

        assertThat(recovered.claimToken()).isNotEqualTo(abandoned.claimToken());
        assertThat(jdbc.queryForObject("select processing_claim_count from notification_deliveries where id=?", Integer.class,
                seeded.deliveryId())).isEqualTo(2);
        assertThat(jdbc.queryForObject("select provider_attempt_count from notification_deliveries where id=?", Integer.class,
                seeded.deliveryId())).isZero();
    }

    @Test
    void repeatedQuietHourDeferralsDoNotConsumeProviderAttempts() {
        var seeded = seedPushDelivery("quiet-deferral");
        java.time.LocalTime now = java.time.LocalTime.now(java.time.ZoneOffset.UTC);
        jdbc.update("update player_notification_settings set quiet_hours_enabled=1,quiet_start=?,quiet_end=? where user_id=?",
                java.sql.Time.valueOf(now.minusHours(2)), java.sql.Time.valueOf(now.plusHours(2)), player.getId());
        NotificationDeliveryWorker worker = new NotificationDeliveryWorker(jdbc, List.of(availablePushSender()), true, 2, 60);

        var first = claimDelivery(worker, seeded.deliveryId());
        worker.deliver(first);
        jdbc.update("update notification_deliveries set available_at=? where id=?",
                Timestamp.from(Instant.parse("2000-01-01T00:00:00Z")), seeded.deliveryId());
        worker.deliver(claimDelivery(worker, seeded.deliveryId()));

        assertThat(jdbc.queryForObject("select status from notification_deliveries where id=?", String.class, seeded.deliveryId()))
                .isEqualTo("DEFERRED");
        assertThat(jdbc.queryForObject("select deferral_count from notification_deliveries where id=?", Integer.class,
                seeded.deliveryId())).isEqualTo(2);
        assertThat(jdbc.queryForObject("select provider_attempt_count from notification_deliveries where id=?", Integer.class,
                seeded.deliveryId())).isZero();
    }

    @Test
    void quietHoursUseThePlayersIanaTimezone() {
        var seeded = seedPushDelivery("timezone-quiet-hours");
        var zone = java.time.ZoneId.of("America/Los_Angeles");
        var localNow = java.time.LocalTime.now(zone);
        jdbc.update("update player_notification_settings set quiet_hours_enabled=1,quiet_start=?,quiet_end=?,timezone=? where user_id=?",
                java.sql.Time.valueOf(localNow.minusHours(2)), java.sql.Time.valueOf(localNow.plusHours(2)), zone.getId(), player.getId());
        var worker = new NotificationDeliveryWorker(jdbc, List.of(availablePushSender()), true, 2, 60);

        worker.deliver(claimDelivery(worker, seeded.deliveryId()));

        assertThat(jdbc.queryForObject("select status from notification_deliveries where id=?", String.class, seeded.deliveryId()))
                .isEqualTo("DEFERRED");
        assertThat(jdbc.queryForObject("select last_error_code from notification_deliveries where id=?", String.class, seeded.deliveryId()))
                .isEqualTo("PLAYER_QUIET_HOURS");
    }

    @Test
    void frequencyLimitDefersWithoutConsumingProviderAttempts() {
        var prior = seedPushDelivery("frequency-prior");
        jdbc.update("update notification_deliveries set status='SENT',sent_at=? where id=?",
                Timestamp.from(Instant.now().plusSeconds(86_400)), prior.deliveryId());
        var next = seedPushDelivery("frequency-next");
        jdbc.update("update player_notification_settings set frequency_limit_hours=1 where user_id=?", player.getId());
        assertThat(jdbc.queryForObject("select count(*) from notification_deliveries d join notification_recipients r on r.id=d.recipient_id where r.user_id=? and d.channel='PUSH' and d.status='SENT' and d.sent_at is not null", Integer.class, player.getId())).isGreaterThan(0);
        assertThat(jdbc.queryForObject("select frequency_limit_hours from player_notification_settings where user_id=?", Integer.class, player.getId())).isEqualTo(1);
        NotificationDeliveryWorker worker = new NotificationDeliveryWorker(jdbc, List.of(availablePushSender()), true, 2, 60);

        worker.deliver(claimDelivery(worker, next.deliveryId()));

        assertThat(jdbc.queryForObject("select status from notification_deliveries where id=?", String.class, next.deliveryId()))
                .isEqualTo("DEFERRED");
        assertThat(jdbc.queryForObject("select last_error_code from notification_deliveries where id=?", String.class,
                next.deliveryId())).isEqualTo("FREQUENCY_LIMIT");
        assertThat(jdbc.queryForObject("select provider_attempt_count from notification_deliveries where id=?", Integer.class,
                next.deliveryId())).isZero();
    }

    @Test
    void recentGamePushDoesNotThrottleAnAnnouncementCategory() {
        var prior = seedPushDelivery("category-bucket-prior");
        jdbc.update("update notification_deliveries set status='SENT',sent_at=? where id=?",
                Timestamp.from(Instant.now()), prior.deliveryId());
        var next = seedPushDelivery("category-bucket-next");
        jdbc.update("update notifications set category='ANNOUNCEMENT' where id=?", next.notificationId());
        jdbc.update("insert into notification_rules(category,channel,enabled,updated_at) values ('ANNOUNCEMENT','PUSH',1,current_timestamp(6)) on duplicate key update enabled=1");
        jdbc.update("insert into notification_preferences(user_id,category,channel,enabled,updated_at) values (?,'ANNOUNCEMENT','PUSH',1,current_timestamp(6)) on duplicate key update enabled=1", player.getId());
        jdbc.update("update player_notification_settings set frequency_limit_hours=1 where user_id=?", player.getId());
        var sender = availablePushSender();
        var worker = new NotificationDeliveryWorker(jdbc, List.of(sender), true, 2, 60);

        worker.deliver(claimDelivery(worker, next.deliveryId()));

        assertThat(jdbc.queryForObject("select status from notification_deliveries where id=?", String.class, next.deliveryId()))
                .isEqualTo("SENT");
        org.mockito.Mockito.verify(sender).send(eq(next.notificationId()), eq(player.getId()), org.mockito.ArgumentMatchers.any(Runnable.class));
    }

    @Test
    void financialUpdateBypassesOptionalTimingButStillUsesPushEligibility() {
        var prior = seedPushDelivery("financial-timing-prior");
        jdbc.update("update notifications set category='DEPOSIT' where id=?", prior.notificationId());
        jdbc.update("update notification_deliveries set status='SENT',sent_at=? where id=?",
                Timestamp.from(Instant.now()), prior.deliveryId());
        var financial = seedPushDelivery("financial-timing-current");
        jdbc.update("update notifications set category='DEPOSIT' where id=?", financial.notificationId());
        jdbc.update("insert into notification_rules(category,channel,enabled,updated_at) values ('DEPOSIT','PUSH',1,current_timestamp(6)) on duplicate key update enabled=1");
        jdbc.update("insert into notification_preferences(user_id,category,channel,enabled,updated_at) values (?,'DEPOSIT','PUSH',1,current_timestamp(6)) on duplicate key update enabled=1", player.getId());
        java.time.LocalTime now = java.time.LocalTime.now(java.time.ZoneOffset.UTC);
        jdbc.update("update player_notification_settings set quiet_hours_enabled=1,quiet_start=?,quiet_end=?,frequency_limit_hours=1 where user_id=?",
                java.sql.Time.valueOf(now.minusHours(2)), java.sql.Time.valueOf(now.plusHours(2)), player.getId());
        var sender = availablePushSender();
        var worker = new NotificationDeliveryWorker(jdbc, List.of(sender), true, 2, 60);

        worker.deliver(claimDelivery(worker, financial.deliveryId()));

        assertThat(jdbc.queryForObject("select status from notification_deliveries where id=?", String.class, financial.deliveryId()))
                .isEqualTo("SENT");
        org.mockito.Mockito.verify(sender).send(eq(financial.notificationId()), eq(player.getId()), org.mockito.ArgumentMatchers.any(Runnable.class));
    }

    @Test
    void deferredDeliveryExpiresWithoutBeingClaimedForProviderWork() {
        var seeded = seedPushDelivery("defer-expiration");
        java.time.LocalTime now = java.time.LocalTime.now(java.time.ZoneOffset.UTC);
        jdbc.update("update player_notification_settings set quiet_hours_enabled=1,quiet_start=?,quiet_end=? where user_id=?",
                java.sql.Time.valueOf(now.minusHours(2)), java.sql.Time.valueOf(now.plusHours(2)), player.getId());
        NotificationDeliveryWorker worker = new NotificationDeliveryWorker(jdbc, List.of(availablePushSender()), true, 2, 60);
        worker.deliver(claimDelivery(worker, seeded.deliveryId()));
        jdbc.update("update notifications n join notification_recipients r on r.notification_id=n.id " +
                "join notification_deliveries d on d.recipient_id=r.id set n.expires_at=? where d.id=?",
                Timestamp.from(Instant.now().minusSeconds(1)), seeded.deliveryId());

        assertThat(worker.claim(1, 60).stream().noneMatch(d -> d.id() == seeded.deliveryId())).isTrue();
        assertThat(jdbc.queryForObject("select status from notification_deliveries where id=?", String.class, seeded.deliveryId()))
                .isEqualTo("EXPIRED");
    }

    @Test
    void permanentDeviceFailureIsTerminalAndTransientFailuresExhaustProviderBudget() {
        var invalid = seedPushDelivery("invalid-device");
        NotificationDeliverySender permanentSender = mock(NotificationDeliverySender.class);
        when(permanentSender.channel()).thenReturn(NotificationChannel.PUSH);
        when(permanentSender.isAvailable()).thenReturn(true);
        org.mockito.Mockito.doAnswer(invocation -> {
            invocation.<Runnable>getArgument(2).run();
            throw new com.bakaroo.bingo.backend.feature.notification.service.PermanentNotificationDeliveryException("FCM_NO_VALID_DEVICE");
        }).when(permanentSender).send(eq(invalid.notificationId()), eq(player.getId()), org.mockito.ArgumentMatchers.any(Runnable.class));
        NotificationDeliveryWorker permanentWorker = new NotificationDeliveryWorker(jdbc, List.of(permanentSender), true, 2, 60);
        permanentWorker.deliver(claimDelivery(permanentWorker, invalid.deliveryId()));
        assertThat(jdbc.queryForObject("select status from notification_deliveries where id=?", String.class, invalid.deliveryId()))
                .isEqualTo("FAILED");
        assertThat(jdbc.queryForObject("select provider_failure_count from notification_deliveries where id=?", Integer.class,
                invalid.deliveryId())).isEqualTo(1);

        var transientFailure = seedPushDelivery("retry-exhaustion");
        NotificationDeliverySender transientSender = mock(NotificationDeliverySender.class);
        when(transientSender.channel()).thenReturn(NotificationChannel.PUSH);
        when(transientSender.isAvailable()).thenReturn(true);
        org.mockito.Mockito.doAnswer(invocation -> {
            invocation.<Runnable>getArgument(2).run();
            throw new TransientNotificationDeliveryException("FCM_TIMEOUT");
        }).when(transientSender).send(eq(transientFailure.notificationId()), eq(player.getId()), org.mockito.ArgumentMatchers.any(Runnable.class));
        NotificationDeliveryWorker retryWorker = new NotificationDeliveryWorker(jdbc, List.of(transientSender), true, 2, 60);
        retryWorker.deliver(claimDelivery(retryWorker, transientFailure.deliveryId()));
        jdbc.update("update notification_deliveries set available_at=? where id=?",
                Timestamp.from(Instant.parse("2000-01-01T00:00:00Z")), transientFailure.deliveryId());
        retryWorker.deliver(claimDelivery(retryWorker, transientFailure.deliveryId()));
        assertThat(jdbc.queryForObject("select status from notification_deliveries where id=?", String.class,
                transientFailure.deliveryId())).isEqualTo("FAILED");
        assertThat(jdbc.queryForObject("select provider_attempt_count from notification_deliveries where id=?", Integer.class,
                transientFailure.deliveryId())).isEqualTo(2);
        assertThat(jdbc.queryForObject("select provider_failure_count from notification_deliveries where id=?", Integer.class,
                transientFailure.deliveryId())).isEqualTo(2);
    }

    private long createEvent(String prefix) {
        String key = key(prefix);
        long id = events.insert(key, "TEST_EVENT", NotificationCategory.GAME, NotificationPriority.NORMAL, "{}", Instant.now());
        due(key);
        return id;
    }

    private String key(String prefix) {
        String key = prefix + "-" + UUID.randomUUID();
        eventKeys.add(key);
        return key;
    }

    private void due(String key) {
        jdbc.update("update notification_events set available_at=? where event_key=?",
                Timestamp.from(Instant.parse("2000-01-01T00:00:00Z")), key);
    }

    private SeededDelivery seedPushDelivery(String prefix) {
        jdbc.update("insert into notification_event_channel_defaults(event_type,channel,enabled,updated_at) values ('TEST_EVENT','PUSH',1,current_timestamp(6)) on duplicate key update enabled=1");
        jdbc.update("update notification_rules set enabled=1 where category='GAME' and channel='PUSH'");
        jdbc.update("insert into player_notification_settings(user_id,push_enabled,timezone,quiet_hours_enabled,frequency_limit_hours,updated_at) values (?,1,'UTC',0,0,current_timestamp(6)) on duplicate key update push_enabled=1,quiet_hours_enabled=0,frequency_limit_hours=0", player.getId());
        jdbc.update("insert into notification_preferences(user_id,category,channel,enabled,updated_at) values (?,'GAME','PUSH',1,current_timestamp(6)) on duplicate key update enabled=1", player.getId());
        String key = key(prefix);
        long notificationId = eventService.enqueue(request(key));
        due(key);
        var event = events.claim(1, 6, 60).stream().filter(e -> e.eventKey().equals(key)).findFirst().orElseThrow();
        outbox.dispatch(event);
        Long recipientId = jdbc.queryForObject("select id from notification_recipients where notification_id=?", Long.class, notificationId);
        jdbc.update("update notification_deliveries set status='PENDING',available_at=current_timestamp(6),attempt_count=0 where recipient_id=? and channel='PUSH'", recipientId);
        Long deliveryId = jdbc.queryForObject("select id from notification_deliveries where recipient_id=? and channel='PUSH'", Long.class, recipientId);
        return new SeededDelivery(notificationId, deliveryId);
    }

    private NotificationDelivery claimDelivery(NotificationDeliveryWorker worker, long deliveryId) {
        return worker.claim(1, 60).stream().filter(d -> d.id() == deliveryId).findFirst().orElseThrow();
    }

    private NotificationEventRequest request(String key) {
        return new NotificationEventRequest(key, "TEST_EVENT", NotificationCategory.GAME,
                NotificationPriority.NORMAL, List.of(player.getId()), "Title", null, null,
                "Body", null, null, "/games", null, null);
    }

    private NotificationDeliverySender availablePushSender() {
        NotificationDeliverySender sender = mock(NotificationDeliverySender.class);
        when(sender.channel()).thenReturn(NotificationChannel.PUSH);
        when(sender.isAvailable()).thenReturn(true);
        return sender;
    }

    private record SeededDelivery(long notificationId, long deliveryId) { }
}
