package com.bakaroo.bingo.backend.feature.notification.service;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.bakaroo.bingo.backend.feature.notification.entity.NotificationChannel;
import com.bakaroo.bingo.backend.feature.notification.entity.NotificationDelivery;
import com.bakaroo.bingo.backend.feature.notification.entity.NotificationDeliveryStatus;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.ResultSetExtractor;

@ExtendWith(MockitoExtension.class)
class NotificationDeliveryWorkerTest {
    @Mock JdbcTemplate jdbc;
    @Mock NotificationDeliverySender sender;

    @Test
    void transientFirebaseProviderFailureIsRetriedOutsideTheBusinessTransaction() {
        when(sender.channel()).thenReturn(NotificationChannel.PUSH);
        when(sender.isAvailable()).thenReturn(true);
        when(jdbc.query(contains("select id from notification_deliveries"), any(RowMapper.class), eq(9L), eq("token-9")))
                .thenReturn(List.of(9L));
        when(jdbc.queryForObject(contains("expires_at"), eq(Boolean.class), eq(9L))).thenReturn(false);
        when(jdbc.queryForObject(contains("select n.id"), any(RowMapper.class), eq(9L)))
                .thenReturn(new long[] {55L, 71L});
        when(jdbc.query(contains("select n.category,e.event_type"), any(RowMapper.class), eq(9L)))
                .thenReturn(java.util.Collections.singletonList(new String[] {"GAME", "TEST_PUSH_EVENT"}));
        when(jdbc.query(contains("select enabled"), any(ResultSetExtractor.class), any(Object[].class)))
                .thenReturn(true);
        when(jdbc.query(contains("select push_enabled"), any(ResultSetExtractor.class), any(Object[].class)))
                .thenReturn(true);
        when(jdbc.update(contains("provider_attempt_count=d.provider_attempt_count+1"), eq(9L), eq("token-9"), eq(4)))
                .thenReturn(1);
        org.mockito.Mockito.doAnswer(invocation -> {
            invocation.<Runnable>getArgument(2).run();
            throw new TransientNotificationDeliveryException("FCM_TIMEOUT");
        }).when(sender).send(eq(55L), eq(71L), any(Runnable.class));
        var worker = new NotificationDeliveryWorker(jdbc, List.of(sender), true, 4, 60);
        when(jdbc.update(contains("set locked_until=date_add"), eq(60), eq(9L), eq("token-9"))).thenReturn(1);
        var delivery = pending(9L, 1);

        worker.deliver(delivery);

        verify(jdbc).update(contains("set status = 'RETRYING'"), any(Timestamp.class), eq("FCM_TIMEOUT"),
                any(Timestamp.class), eq(9L), eq("token-9"));
    }

    @Test
    void unavailableProviderSkipsDeliveryWithoutCallingProvider() {
        when(sender.channel()).thenReturn(NotificationChannel.PUSH);
        when(sender.isAvailable()).thenReturn(false);
        when(jdbc.query(contains("select id from notification_deliveries"), any(RowMapper.class), eq(10L), eq("token-10")))
                .thenReturn(List.of(10L));
        var worker = new NotificationDeliveryWorker(jdbc, List.of(sender), true, 4, 60);

        worker.deliver(pending(10L, 1));

        verify(jdbc).update(contains("set status = ?"), eq("SKIPPED"), isNull(),
                eq("CHANNEL_UNAVAILABLE"), any(Timestamp.class), eq(0), eq(10L), eq("token-10"));
        verify(sender, never()).send(anyLong(), anyLong());
    }

    private static NotificationDelivery pending(long id, int attempts) {
        return new NotificationDelivery(id, id, NotificationChannel.PUSH, NotificationDeliveryStatus.PENDING,
                attempts, Instant.now(), null, "token-" + id);
    }
}
