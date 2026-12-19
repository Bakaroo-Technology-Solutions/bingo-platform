package com.bakaroo.bingo.backend.feature.notification.service;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.bakaroo.bingo.backend.feature.notification.entity.NotificationChannel;
import com.bakaroo.bingo.backend.feature.notification.entity.NotificationDelivery;
import com.bakaroo.bingo.backend.feature.notification.entity.NotificationDeliveryStatus;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

class NotificationDeliveryFailureTest {
    @Test
    void transientPushProviderFailureIsScheduledForRetryWithoutEscapingToBusinessFlow() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        NotificationDeliverySender sender = mock(NotificationDeliverySender.class);
        when(sender.channel()).thenReturn(NotificationChannel.PUSH);
        when(jdbc.queryForObject(anyString(), eq(Boolean.class), eq(7L))).thenReturn(false);
        when(jdbc.queryForObject(anyString(), any(RowMapper.class), eq(9L))).thenReturn(new long[] {51L, 7L});
        doThrow(new TransientNotificationDeliveryException("PROVIDER_TIMEOUT"))
                .when(sender).send(anyLong(), anyLong());

        NotificationDeliveryWorker worker = new NotificationDeliveryWorker(jdbc, java.util.List.of(sender), true, 6);
        worker.deliver(new NotificationDelivery(9L, 51L, NotificationChannel.PUSH,
                NotificationDeliveryStatus.PROCESSING, 1, Instant.now(), null));

        verify(jdbc).update(anyString(), any(Object[].class));
    }
}
