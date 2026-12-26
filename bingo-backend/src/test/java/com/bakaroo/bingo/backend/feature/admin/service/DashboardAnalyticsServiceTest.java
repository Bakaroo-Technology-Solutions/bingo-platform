package com.bakaroo.bingo.backend.feature.admin.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.when;

import java.sql.Timestamp;
import java.sql.Date;
import java.sql.ResultSet;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;

class DashboardAnalyticsServiceTest {
    private final NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
    private final DashboardAnalyticsService service = new DashboardAnalyticsService(jdbc);

    @Test
    @SuppressWarnings({ "unchecked", "rawtypes" })
    void buildsSevenAndNinetyDayAddisRangesAndKeepsObservedEmptyDays() {
        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        when(jdbc.query(sql.capture(), any(RowMapper.class))).thenReturn(List.of(new long[] { 12, 9, 2 }));
        // At 21:30 UTC, Addis Ababa has already advanced to December 16.
        var seven = service.at(7, Instant.parse("2026-12-15T21:30:00Z"));
        assertEquals(7, seven.daily().size());
        assertEquals("2026-12-10", seven.daily().getFirst().date().toString());
        assertEquals("2026-12-16", seven.daily().getLast().date().toString());
        assertEquals(0L, seven.participatingPlayersToday());
        assertEquals(9L, seven.activePlayerAccounts());
        assertTrue(sql.getValue().contains("identity_type='PLAYER'"));

        assertEquals(90, service.at(90, Instant.parse("2026-12-15T21:30:00Z")).daily().size());
        assertEquals(30, service.at(30, Instant.parse("2026-12-15T21:30:00Z")).daily().size());
        assertThrows(RuntimeException.class, () -> service.at(14, Instant.now()));
    }

    @Test
    @SuppressWarnings({ "unchecked", "rawtypes" })
    void boundsDailyQueriesAndUsesActualSessionStartForParticipation() {
        when(jdbc.query(anyString(), any(RowMapper.class))).thenReturn(List.of(new long[] { 0, 0, 0 }));
        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<SqlParameterSource> parameters = ArgumentCaptor.forClass(SqlParameterSource.class);
        service.at(7, Instant.parse("2026-12-15T21:30:00Z"));
        org.mockito.Mockito.verify(jdbc, org.mockito.Mockito.times(4))
                .query(sql.capture(), parameters.capture(), any(org.springframework.jdbc.core.RowCallbackHandler.class));
        assertTrue(sql.getAllValues().stream().anyMatch(query -> query.contains("s.started_at>=:from")
                && query.contains("count(distinct t.owner_id)")));
        assertTrue(sql.getAllValues().stream().anyMatch(query -> query.contains("s.state in ('CLOSED','SETTLED')")));
        assertEquals(Timestamp.from(Instant.parse("2026-12-09T21:00:00Z")), parameters.getValue().getValue("from"));
        assertEquals(Timestamp.from(Instant.parse("2026-12-16T21:00:00Z")), parameters.getValue().getValue("to"));
    }

    @Test
    @SuppressWarnings({ "unchecked", "rawtypes" })
    void mapsEveryPlayerAndGameMetricFromAggregatedRows() throws Exception {
        when(jdbc.query(anyString(), any(RowMapper.class))).thenAnswer(invocation -> {
            ResultSet row = mock(ResultSet.class);
            when(row.getLong("total")).thenReturn(120L);
            when(row.getLong("active")).thenReturn(100L);
            when(row.getLong("suspended")).thenReturn(3L);
            RowMapper<long[]> mapper = invocation.getArgument(1);
            return List.of(mapper.mapRow(row, 0));
        });
        doAnswer(invocation -> {
            String sql = invocation.getArgument(0);
            RowCallbackHandler callback = invocation.getArgument(2);
            ResultSet row = mock(ResultSet.class);
            when(row.getDate("business_date")).thenReturn(Date.valueOf("2026-12-16"));
            long value = sql.contains("from users u") ? 6L
                    : sql.contains("count(distinct t.owner_id)") ? 8L
                    : sql.contains("s.state in") ? 2L : 25L;
            when(row.getLong("metric")).thenReturn(value);
            callback.processRow(row);
            return null;
        }).when(jdbc).query(anyString(), any(SqlParameterSource.class), any(RowCallbackHandler.class));

        var result = service.at(7, Instant.parse("2026-12-15T21:30:00Z"));
        assertEquals(120, result.totalRegisteredPlayers());
        assertEquals(100, result.activePlayerAccounts());
        assertEquals(3, result.suspendedPlayerAccounts());
        assertEquals(6, result.newRegistrationsToday());
        assertEquals(8, result.participatingPlayersToday());
        assertEquals(2, result.daily().getLast().sessionsCompleted());
        assertEquals(25, result.daily().getLast().ticketsSold());
        assertEquals(0, result.daily().getFirst().newRegistrations());
    }

}
