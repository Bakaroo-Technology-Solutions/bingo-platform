package com.bakaroo.bingo.backend.feature.admin.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.bakaroo.bingo.backend.common.exception.BadRequestException;
import com.bakaroo.bingo.backend.feature.game.entity.GameSessionState;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;

@ExtendWith(MockitoExtension.class)
class AdminGamePerformanceReportServiceTest {
    @Mock
    NamedParameterJdbcTemplate jdbc;

    AdminGamePerformanceReportService service;

    @BeforeEach
    void setUp() {
        service = new AdminGamePerformanceReportService(jdbc);
    }

    @Test
    void returnsCurrencyTotalsAndPaginatedStartedSessions() throws SQLException {
        when(jdbc.queryForObject(anyString(), any(SqlParameterSource.class), eq(Long.class))).thenReturn(201L);
        doAnswer(invocation -> {
            String sql = invocation.getArgument(0);
            @SuppressWarnings("unchecked")
            RowMapper<Object> mapper = (RowMapper<Object>) invocation.getArgument(2);
            return List.of(mapper.mapRow(resultSet(sql), 0));
        }).when(jdbc).query(anyString(), any(SqlParameterSource.class), any(RowMapper.class));

        Instant from = Instant.parse("2026-12-01T00:00:00Z");
        Instant to = Instant.parse("2026-12-14T00:00:00Z");
        var report = service.report(from, to, " Friday ", "etb", GameSessionState.SETTLED,
                PageRequest.of(1, 150));

        assertThat(report.page()).isEqualTo(1);
        assertThat(report.size()).isEqualTo(100);
        assertThat(report.totalElements()).isEqualTo(201);
        assertThat(report.totalPages()).isEqualTo(3);
        assertThat(report.content()).containsExactly(new com.bakaroo.bingo.backend.feature.admin.dto
                .AdminGamePerformanceSessionResponse(
                        42L, "Evening room", "Friday game", "SETTLED",
                        Instant.parse("2026-12-10T18:00:00Z"), "ETB", 5,
                        "50.00", "30.00", "5.00"));
        assertThat(report.currencyTotals()).containsExactly(new com.bakaroo.bingo.backend.feature.admin.dto
                .AdminGamePerformanceCurrencyTotals("ETB", 5, "50.00", "30.00", "5.00"));

        ArgumentCaptor<SqlParameterSource> parameters = ArgumentCaptor.forClass(SqlParameterSource.class);
        verify(jdbc).queryForObject(anyString(), parameters.capture(), eq(Long.class));
        MapSqlParameterSource bound = (MapSqlParameterSource) parameters.getValue();
        assertThat(bound.getValue("from")).isEqualTo(Timestamp.from(from));
        assertThat(bound.getValue("to")).isEqualTo(Timestamp.from(to));
        assertThat(bound.getValue("currency")).isEqualTo("ETB");
        assertThat(bound.getValue("state")).isEqualTo("SETTLED");
        assertThat(bound.getValue("query")).isEqualTo("%friday%");

        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(jdbc, times(2)).query(sql.capture(), any(SqlParameterSource.class), any(RowMapper.class));
        assertThat(sql.getAllValues()).allSatisfy(query -> {
            assertThat(query).contains("TICKET_REFUND_CREDIT", "CANCELLED_TICKET");
            assertThat(query).contains("p.status='SETTLED'");
            assertThat(query).contains("minimum_house_margin_bps");
        });
    }

    @Test
    void rejectsInvalidCurrencyBeforeQuerying() {
        assertThatThrownBy(() -> service.report(
                Instant.parse("2026-12-01T00:00:00Z"),
                Instant.parse("2026-12-02T00:00:00Z"),
                null,
                "ETB!",
                null,
                PageRequest.of(0, 100)))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("Currency must be a three-letter code");

        verifyNoInteractions(jdbc);
    }

    @Test
    void appliesAllowlistedServerSideSortAndStableIdTieBreaker() {
        when(jdbc.queryForObject(anyString(), any(SqlParameterSource.class), eq(Long.class))).thenReturn(0L);
        when(jdbc.query(anyString(), any(SqlParameterSource.class), any(RowMapper.class))).thenReturn(List.of());

        service.report(Instant.parse("2026-12-01T00:00:00Z"), Instant.parse("2026-12-02T00:00:00Z"),
                null, null, null, PageRequest.of(0, 25,
                        org.springframework.data.domain.Sort.by(
                                org.springframework.data.domain.Sort.Order.asc("startedAt"),
                                org.springframework.data.domain.Sort.Order.desc("currency"))));

        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(jdbc, times(2)).query(sql.capture(), any(SqlParameterSource.class), any(RowMapper.class));
        assertThat(sql.getAllValues().getFirst()).contains("order by started_at asc, currency_snapshot desc, id desc");
    }

    private ResultSet resultSet(String sql) throws SQLException {
        ResultSet result = mock(ResultSet.class);
        when(result.getString("currency_snapshot")).thenReturn("ETB");
        when(result.getLong("net_ticket_count")).thenReturn(5L);
        when(result.getBigDecimal("net_ticket_sales")).thenReturn(new BigDecimal("50.00"));
        when(result.getBigDecimal("settled_prizes")).thenReturn(new BigDecimal("30.00"));
        when(result.getBigDecimal("required_platform_retention")).thenReturn(new BigDecimal("5.00"));
        if (sql.contains("group by currency_snapshot")) return result;

        when(result.getLong("id")).thenReturn(42L);
        when(result.getString("room_name")).thenReturn("Evening room");
        when(result.getString("session_name")).thenReturn("Friday game");
        when(result.getString("state")).thenReturn("SETTLED");
        when(result.getTimestamp("started_at")).thenReturn(Timestamp.from(Instant.parse("2026-12-10T18:00:00Z")));
        return result;
    }
}
