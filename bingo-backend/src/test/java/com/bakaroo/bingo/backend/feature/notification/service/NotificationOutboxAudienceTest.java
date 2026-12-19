package com.bakaroo.bingo.backend.feature.notification.service;

import static org.mockito.ArgumentMatchers.any;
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
    void expandsParticipatingPlayersOnTheIsolatedOutboxWorker() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        NotificationEventRepository events = mock(NotificationEventRepository.class);
        NotificationOutboxWorker worker = new NotificationOutboxWorker(jdbc, events, false);
        NotificationEvent event = new NotificationEvent(25L, "game-started:session:81", "GAME_STARTED",
                NotificationCategory.GAME, NotificationPriority.HIGH, NotificationEventStatus.PROCESSING,
                1, Instant.now(), Instant.now());

        when(jdbc.queryForObject(eq("select id, expires_at from notifications where event_id = ?"),
                any(RowMapper.class), eq(25L))).thenReturn(new NotificationOutboxWorker.Notice(42L, null));
        when(jdbc.queryForObject(contains("$.audience"), eq(String.class), eq(25L)))
                .thenReturn("SESSION_TICKET_HOLDERS");
        when(jdbc.queryForObject(contains("$.sessionId"), eq(Long.class), eq(25L))).thenReturn(81L);
        when(jdbc.query(eq("select id, user_id from notification_recipients where notification_id = ? order by id"),
                any(RowMapper.class), eq(42L))).thenReturn(List.of());

        worker.dispatch(event);

        verify(jdbc).update(contains("insert ignore into notification_recipients"), eq(42L), eq(81L));
        verify(events).markSent(25L);
    }
}
