package com.bakaroo.bingo.backend.feature.admin.service;

import com.bakaroo.bingo.backend.common.exception.BadRequestException;
import com.bakaroo.bingo.backend.feature.admin.dto.DashboardAnalyticsDay;
import com.bakaroo.bingo.backend.feature.admin.dto.DashboardAnalyticsResponse;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class DashboardAnalyticsService {
    private static final ZoneId BUSINESS_ZONE = ZoneId.of("Africa/Addis_Ababa");
    // JDBC connections store/read timestamps in UTC; Addis Ababa is UTC+03 without DST.
    private static final String DAY = "date(date_add(%s, interval 3 hour))";
    private final NamedParameterJdbcTemplate jdbc;

    public DashboardAnalyticsService(NamedParameterJdbcTemplate jdbc) { this.jdbc = jdbc; }

    public static void validateDays(int days) {
        if (days != 7 && days != 30 && days != 90) {
            throw new BadRequestException("INVALID_TREND_RANGE", "Dashboard range must be 7, 30 or 90 days");
        }
    }

    @Transactional(readOnly = true)
    public DashboardAnalyticsResponse get(int days) { return at(days, Instant.now()); }

    DashboardAnalyticsResponse at(int days, Instant now) {
        validateDays(days);
        LocalDate today = now.atZone(BUSINESS_ZONE).toLocalDate();
        LocalDate first = today.minusDays(days - 1L);
        MapSqlParameterSource range = new MapSqlParameterSource()
                .addValue("from", Timestamp.from(first.atStartOfDay(BUSINESS_ZONE).toInstant()))
                .addValue("to", Timestamp.from(today.plusDays(1).atStartOfDay(BUSINESS_ZONE).toInstant()));
        List<long[]> totals = jdbc.query("""
                select count(*) as total,
                       coalesce(sum(case when u.status='ACTIVE' then 1 else 0 end), 0) as active,
                       coalesce(sum(case when u.status='SUSPENDED' then 1 else 0 end), 0) as suspended
                from users u where u.identity_type='PLAYER'
                """, (rs, row) -> new long[] { rs.getLong("total"), rs.getLong("active"), rs.getLong("suspended") });
        if (totals.size() != 1) throw new IllegalStateException("Player totals unavailable");

        Map<LocalDate, Long> registrations = grouped("""
                select %s as business_date, count(*) as metric
                from users u
                where u.created_at>=:from and u.created_at<:to
                  and u.identity_type='PLAYER'
                group by business_date
                """.formatted(DAY.formatted("u.created_at")), range);
        Map<LocalDate, Long> participants = grouped("""
                select %s as business_date, count(distinct t.owner_id) as metric
                from bingo_sessions s join bingo_tickets t on t.session_id=s.id
                join users u on u.id=t.owner_id and u.identity_type='PLAYER'
                where s.started_at>=:from and s.started_at<:to
                group by business_date
                """.formatted(DAY.formatted("s.started_at")), range);
        Map<LocalDate, Long> completed = grouped("""
                select %s as business_date, count(*) as metric
                from bingo_sessions s
                where s.ended_at>=:from and s.ended_at<:to and s.state in ('CLOSED','SETTLED')
                group by business_date
                """.formatted(DAY.formatted("s.ended_at")), range);
        Map<LocalDate, Long> tickets = grouped("""
                select %s as business_date, count(*) as metric
                from bingo_tickets t join users u on u.id=t.owner_id and u.identity_type='PLAYER'
                where t.purchased_at>=:from and t.purchased_at<:to
                group by business_date
                """.formatted(DAY.formatted("t.purchased_at")), range);
        List<DashboardAnalyticsDay> daily = new ArrayList<>(days);
        for (LocalDate day = first; !day.isAfter(today); day = day.plusDays(1)) {
            daily.add(new DashboardAnalyticsDay(day, registrations.getOrDefault(day, 0L),
                    participants.getOrDefault(day, 0L), completed.getOrDefault(day, 0L),
                    tickets.getOrDefault(day, 0L)));
        }
        long[] counts = totals.get(0);
        return new DashboardAnalyticsResponse(now, BUSINESS_ZONE.getId(), days,
                counts[0], counts[1], counts[2], registrations.getOrDefault(today, 0L),
                participants.getOrDefault(today, 0L), daily);
    }

    private Map<LocalDate, Long> grouped(String sql, MapSqlParameterSource range) {
        Map<LocalDate, Long> result = new HashMap<>();
        jdbc.query(sql, range, (org.springframework.jdbc.core.RowCallbackHandler) rs ->
                result.put(rs.getDate("business_date").toLocalDate(), rs.getLong("metric")));
        return result;
    }
}
