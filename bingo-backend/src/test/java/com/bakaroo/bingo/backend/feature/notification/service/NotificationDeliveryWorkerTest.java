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

@ExtendWith(MockitoExtension.class)
class NotificationDeliveryWorkerTest {
    @Mock JdbcTemplate jdbc;
    @Mock NotificationDeliverySender sender;

    @Test
    void transientFirebaseProviderFailureIsRetriedOutsideTheBusinessTransaction() {
        when(sender.channel()).thenReturn(NotificationChannel.PUSH);
        when(sender.isAvailable()).thenReturn(true);
        when(jdbc.queryForObject(contains("expires_at"), eq(Boolean.class), eq(9L))).thenReturn(false);
        when(jdbc.queryForObject(contains("select n.id"), any(RowMapper.class), eq(9L)))
                .thenReturn(new long[] {55L, 71L});
        doThrow(new TransientNotificationDeliveryException("FCM_TIMEOUT"))
                .when(sender).send(55L, 71L);
        var worker = new NotificationDeliveryWorker(jdbc, List.of(sender), true, 4);
        var delivery = pending(9L, 1);

        worker.deliver(delivery);

        verify(jdbc).update(contains("set status = 'PENDING'"), any(Timestamp.class), eq("FCM_TIMEOUT"),
                any(Timestamp.class), eq(9L));
    }

    @Test
    void unavailableProviderSkipsDeliveryWithoutCallingProvider() {
        when(sender.channel()).thenReturn(NotificationChannel.PUSH);
        when(sender.isAvailable()).thenReturn(false);
        var worker = new NotificationDeliveryWorker(jdbc, List.of(sender), true, 4);

        worker.deliver(pending(10L, 1));

        verify(jdbc).update(contains("set status = ?"), eq("SKIPPED"), isNull(),
                eq("CHANNEL_UNAVAILABLE"), any(Timestamp.class), eq(10L));
        verify(sender, never()).send(anyLong(), anyLong());
    }

    private static NotificationDelivery pending(long id, int attempts) {
        return new NotificationDelivery(id, id, NotificationChannel.PUSH, NotificationDeliveryStatus.PENDING,
                attempts, Instant.now(), null);
    }
}
