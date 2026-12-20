package com.bakaroo.bingo.backend.feature.notification.service;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.bakaroo.bingo.backend.feature.notification.entity.NotificationCategory;
import com.bakaroo.bingo.backend.feature.notification.entity.NotificationEvent;
import com.bakaroo.bingo.backend.feature.notification.entity.NotificationEventStatus;
import com.bakaroo.bingo.backend.feature.notification.entity.NotificationPriority;
import com.bakaroo.bingo.backend.feature.notification.repository.NotificationEventRepository;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

class NotificationOutboxAudienceTest {
    @SuppressWarnings({"rawtypes", "unchecked"})
    @Test
    void completesAnEmptyAudienceWithBoundedKeysetRecipientRead() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        NotificationEventRepository events = mock(NotificationEventRepository.class);
        NotificationOutboxWorker worker = new NotificationOutboxWorker(jdbc, events, false);
        NotificationEvent event = new NotificationEvent(25L, "game-started:session:81", "GAME_STARTED",
                NotificationCategory.GAME, NotificationPriority.HIGH, NotificationEventStatus.PROCESSING,
                1, Instant.now(), Instant.now(), "claim-25");
        when(events.lockOwnedEvent(25L, "claim-25")).thenReturn(true);
        when(events.renew(25L, "claim-25", 60)).thenReturn(true);
        when(events.markSent(25L, "claim-25")).thenReturn(true);
        when(jdbc.query(contains("select n.id,n.expires_at"), any(RowMapper.class), eq(25L)))
                .thenReturn(List.of(new NotificationOutboxWorker.Notice(42L, null, false, "GAME", "GAME_STARTED",
                        "{}", 0L, null, 0L, false)));
        when(jdbc.query(contains("json_extract"), any(org.springframework.jdbc.core.ResultSetExtractor.class), any(Object[].class)))
                .thenReturn(null);
        when(jdbc.update(contains("broadcast_fanout_complete=1"), eq(25L), eq("claim-25"))).thenReturn(1);
        when(jdbc.query(contains("select nr.id,nr.user_id"), any(RowMapper.class), eq(42L), eq(0L), eq(500)))
                .thenReturn(List.of());

        worker.dispatch(event);

        verify(jdbc).query(contains("order by nr.id limit ?"), any(RowMapper.class), eq(42L), eq(0L), eq(500));
        verify(jdbc).query(argThat(sql -> sql.contains("player_game_reminder_preferences")
                        && sql.contains("case when e.event_type in ('NEXT_GAME_AVAILABLE','GAME_AVAILABLE','GAME_REGISTRATION_OPENED')")),
                any(RowMapper.class), eq(42L), eq(0L), eq(500));
        verify(events).markSent(25L, "claim-25");
    }
}
