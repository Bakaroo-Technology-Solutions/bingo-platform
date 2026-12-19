package com.bakaroo.bingo.backend.feature.notification.service;

import com.bakaroo.bingo.backend.feature.notification.entity.NotificationChannel;
import com.google.firebase.messaging.AndroidConfig;
import com.google.firebase.messaging.FirebaseMessaging;
import com.google.firebase.messaging.FirebaseMessagingException;
import com.google.firebase.messaging.Message;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.Executor;
import java.util.concurrent.Future;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(prefix = "app.notifications.fcm", name = "enabled", havingValue = "true")
public class FirebasePushNotificationSender implements NotificationDeliverySender {
    private final FirebaseMessaging messaging;
    private final JdbcTemplate jdbc;
    private final NotificationDeviceTokenService tokens;
    private final long timeoutMillis;
    private final Executor executor;

    public FirebasePushNotificationSender(FirebaseMessaging messaging, JdbcTemplate jdbc,
            NotificationDeviceTokenService tokens, @Value("${app.notifications.fcm.timeout-ms:8000}") long timeoutMillis,
            @Qualifier("fcmExecutor") Executor executor) {
        if (!tokens.isConfigured()) throw new IllegalStateException("FCM_TOKEN_STORAGE_KEYS_UNAVAILABLE");
        this.messaging = messaging; this.jdbc = jdbc; this.tokens = tokens; this.timeoutMillis = Math.max(1000, timeoutMillis); this.executor = executor;
    }

    @Override public NotificationChannel channel() { return NotificationChannel.PUSH; }

    @Override
    public void send(long notificationId, long recipientUserId) {
        send(notificationId, recipientUserId, () -> { });
    }

    @Override
    public void send(long notificationId, long recipientUserId, Runnable beforeProviderAttempt) {
        var eligibility = jdbc.query("""
                select n.category,e.event_type from notifications n
                left join notification_events e on e.id=n.event_id
                join notification_recipients r on r.notification_id=n.id
                where n.id=? and r.user_id=?
                """, (rs, row) -> new Eligibility(rs.getString(1), rs.getString(2)), notificationId,
                recipientUserId).stream().findFirst().orElse(null);
        if (eligibility == null) throw new PermanentNotificationDeliveryException("RECIPIENT_UNAVAILABLE");
        if (!new NotificationEligibilityPolicy(jdbc).externalNotification(notificationId, recipientUserId,
                com.bakaroo.bingo.backend.feature.notification.entity.NotificationCategory.valueOf(eligibility.category()),
                eligibility.eventType(), NotificationChannel.PUSH, true))
            throw new NotificationDeliverySkippedException("CHANNEL_DISABLED");
        Push payload = jdbc.query("""
                select n.category,n.priority,n.deep_link,n.expires_at,n.push_title_en,n.push_title_am,n.push_title_ti,
                       n.push_body_en,n.push_body_am,n.push_body_ti,u.preferred_language
                from notifications n join notification_recipients r on r.notification_id=n.id
                join users u on u.id=r.user_id where n.id=? and r.user_id=? and u.status='ACTIVE'
                  
                """, (rs, row) -> {
                    String language = rs.getString("preferred_language");
                    String suffix = "am".equalsIgnoreCase(language) ? "am" : "ti".equalsIgnoreCase(language) ? "ti" : "en";
                    String title = rs.getString("push_title_" + suffix);
                    String body = rs.getString("push_body_" + suffix);
                    if (title == null || title.isBlank()) title = "Sunset Bingo";
                    if (body == null || body.isBlank()) body = "You have a notification. Open the app to view it.";
                    var expires = rs.getTimestamp("expires_at");
                    return new Push(rs.getString("category"), rs.getString("priority"), title, body,
                            safeLink(rs.getString("deep_link")), expires == null ? null : expires.toInstant());
                }, notificationId, recipientUserId).stream().findFirst().orElse(null);
        if (payload == null) throw new PermanentNotificationDeliveryException("RECIPIENT_UNAVAILABLE");
        var devices = tokens.activeTokens(recipientUserId);
        if (devices.isEmpty()) throw new NotificationDeliverySkippedException("NO_REGISTERED_DEVICE");
        boolean sent = false;
        boolean hadInvalidDestination = false;
        for (var device : devices) {
            if (!tokens.isActive(recipientUserId, device.id())) continue;
            if (!new NotificationEligibilityPolicy(jdbc).externalNotification(notificationId, recipientUserId,
                    com.bakaroo.bingo.backend.feature.notification.entity.NotificationCategory.valueOf(eligibility.category()),
                    eligibility.eventType(), NotificationChannel.PUSH, true))
                throw new NotificationDeliverySkippedException("CHANNEL_DISABLED");
            Message message = Message.builder().setToken(device.token())
                    .setNotification(com.google.firebase.messaging.Notification.builder().setTitle(payload.title()).setBody(payload.body()).build())
                    .putAllData(Map.of("notificationId", Long.toString(notificationId), "deepLink", payload.deepLink(), "category", payload.category()))
                    .setAndroidConfig(AndroidConfig.builder().setPriority(
                                    "CRITICAL".equals(payload.priority()) || "HIGH".equals(payload.priority())
                                            ? AndroidConfig.Priority.HIGH : AndroidConfig.Priority.NORMAL)
                            .setTtl(ttlMillis(payload.expiresAt()))
                            .setNotification(com.google.firebase.messaging.AndroidNotification.builder()
                                    .setChannelId(channelFor(payload.category()))
                                    .setTag("notification-" + notificationId).build()).build()).build();
            Future<String> request = null;
            try {
                request = CompletableFuture.supplyAsync(() -> {
                    try { beforeProviderAttempt.run(); return messaging.send(message); }
                    catch (FirebaseMessagingException failure) { throw new java.util.concurrent.CompletionException(failure); }
                }, executor);
                request.get(timeoutMillis, TimeUnit.MILLISECONDS);
                sent = true;
            } catch (TimeoutException failure) {
                if (request != null) request.cancel(true);
                throw new TransientNotificationDeliveryException("FCM_TIMEOUT");
            } catch (InterruptedException failure) {
                Thread.currentThread().interrupt(); throw new TransientNotificationDeliveryException("FCM_INTERRUPTED");
            } catch (java.util.concurrent.ExecutionException failure) {
                Throwable cause = failure.getCause() instanceof java.util.concurrent.CompletionException c ? c.getCause() : failure.getCause();
                if (cause instanceof FirebaseMessagingException fcm) {
                    String code = fcm.getMessagingErrorCode() == null ? "UNKNOWN" : fcm.getMessagingErrorCode().name();
                    if (code.equals("UNREGISTERED") || code.equals("SENDER_ID_MISMATCH")) {
                        tokens.removeInvalidToken(device.id());
                        hadInvalidDestination = true;
                        continue;
                    }
                    if (code.equals("INVALID_ARGUMENT")) {
                        throw new PermanentNotificationDeliveryException("FCM_" + code);
                    }
                    throw new TransientNotificationDeliveryException("FCM_" + code);
                }
                throw new TransientNotificationDeliveryException("FCM_PROVIDER_ERROR");
            } catch (java.util.concurrent.RejectedExecutionException failure) {
                throw new TransientNotificationDeliveryException("FCM_CAPACITY");
            }
        }
        if (!sent && hadInvalidDestination) throw new PermanentNotificationDeliveryException("FCM_NO_VALID_DEVICE");
        if (!sent) throw new NotificationDeliverySkippedException("NO_VALID_DEVICE");
    }

    private static String safeLink(String value) {
        if (value == null || value.isBlank()) return "/messages";
        if (value.startsWith("/") && !value.startsWith("//") && !value.contains("\\")) return value;
        return "/messages";
    }
    private static long ttlMillis(java.time.Instant expiresAt) {
        if (expiresAt == null) return 3L * 24 * 60 * 60 * 1000;
        return Math.max(0, Math.min(3L * 24 * 60 * 60 * 1000,
                java.time.Duration.between(java.time.Instant.now(), expiresAt).toMillis()));
    }
    private static String channelFor(String category) {
        return switch (category) {
            case "DEPOSIT", "WITHDRAWAL", "WALLET" -> "bingo_financial_updates";
            case "WIN_CLAIM", "PRIZE" -> "bingo_claim_prizes";
            case "ACCOUNT", "SECURITY" -> "bingo_account_security";
            case "GAME", "PRIVATE_GAME" -> "bingo_game_reminders";
            case "SUPPORT" -> "bingo_support";
            default -> "bingo_announcements";
        };
    }
    private record Push(String category, String priority, String title, String body, String deepLink, java.time.Instant expiresAt) { }
    private record Eligibility(String category, String eventType) { }
}
