package com.bakaroo.bingo.backend.feature.admin.service;

import com.bakaroo.bingo.backend.common.exception.BadRequestException;
import com.bakaroo.bingo.backend.common.validation.ReportRangeValidator;
import com.bakaroo.bingo.backend.feature.admin.dto.AdminGamePerformanceCurrencyTotals;
import com.bakaroo.bingo.backend.feature.admin.dto.AdminGamePerformanceReportResponse;
import com.bakaroo.bingo.backend.feature.admin.dto.AdminGamePerformanceSessionResponse;
import com.bakaroo.bingo.backend.feature.game.entity.GameSessionState;
import java.math.RoundingMode;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AdminGamePerformanceReportService {
    private static final int MAX_PAGE_SIZE = 100;

    private static final String FILTERED_SESSIONS = """
            with eligible_sessions as (
                select s.id, r.name as room_name, s.session_name, s.state, s.started_at,
                       s.currency_snapshot, s.ticket_price_snapshot, s.minimum_house_margin_bps,
                       s.minimum_platform_fee_snapshot
                from bingo_sessions s
                join bingo_rooms r on r.id=s.room_id
                where s.started_at is not null
                  and s.started_at >= :from and s.started_at < :to
                  and (:currency is null or s.currency_snapshot=:currency)
                  and (:state is null or s.state=:state)
                  and (:query is null or lower(s.session_name) like :query or lower(r.name) like :query
                       or cast(s.id as char) like :query)
            )
            """;

    private static final String SESSION_METRICS = FILTERED_SESSIONS + """
            , refunded_tickets as (
                select distinct wt.reference_id as ticket_id
                from wallet_transactions wt
                join bingo_tickets t on t.id=wt.reference_id
                join eligible_sessions s on s.id=t.session_id
                where wt.transaction_type='TICKET_REFUND_CREDIT'
                  and wt.reference_type='CANCELLED_TICKET'
            ),
            ticket_totals as (
                select s.id as session_id,
                       coalesce(sum(case when t.id is not null and r.ticket_id is null then 1 else 0 end), 0)
                           as net_ticket_count,
                       coalesce(sum(case when t.id is not null and r.ticket_id is null
                           then s.ticket_price_snapshot else 0 end), 0.00) as net_ticket_sales
                from eligible_sessions s
                left join bingo_tickets t on t.session_id=s.id
                left join refunded_tickets r on r.ticket_id=t.id
                group by s.id
            ),
            settled_prizes as (
                select p.session_id, sum(p.prize_amount) as settled_prizes
                from bingo_prize_entitlements p
                join eligible_sessions s on s.id=p.session_id
                where p.status='SETTLED'
                group by p.session_id
            ),
            session_metrics as (
                select s.id, s.room_name, s.session_name, s.state, s.started_at,
                       s.currency_snapshot, t.net_ticket_count, t.net_ticket_sales,
                       coalesce(p.settled_prizes, 0.00) as settled_prizes,
                       greatest(
                           ceiling(t.net_ticket_sales * coalesce(s.minimum_house_margin_bps, 10000)
                               / 10000 * 100) / 100,
                           coalesce(s.minimum_platform_fee_snapshot, 0.00)
                       ) as required_platform_retention
                from eligible_sessions s
                join ticket_totals t on t.session_id=s.id
                left join settled_prizes p on p.session_id=s.id
            )
            """;

    private final NamedParameterJdbcTemplate jdbc;

    public AdminGamePerformanceReportService(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional(readOnly = true)
    public AdminGamePerformanceReportResponse report(Instant from, Instant to, String query, String currency,
            GameSessionState state, Pageable pageable) {
        ReportRangeValidator.validate(from, to);
        PageRequest page = boundedPage(pageable);
        String normalizedCurrency = normalizeCurrency(currency);
        String normalizedQuery = query == null || query.isBlank()
                ? null
                : "%" + query.trim().toLowerCase(Locale.ROOT) + "%";
        MapSqlParameterSource parameters = new MapSqlParameterSource()
                .addValue("from", Timestamp.from(from))
                .addValue("to", Timestamp.from(to))
                .addValue("currency", normalizedCurrency)
                .addValue("state", state == null ? null : state.name())
                .addValue("query", normalizedQuery);

        Long total = jdbc.queryForObject(FILTERED_SESSIONS + " select count(*) from eligible_sessions",
                parameters, Long.class);
        MapSqlParameterSource pagedParameters = new MapSqlParameterSource()
                .addValues(parameters.getValues())
                .addValue("limit", page.getPageSize())
                .addValue("offset", page.getOffset());
        List<AdminGamePerformanceSessionResponse> rows = jdbc.query(SESSION_METRICS + """
                select id, room_name, session_name, state, started_at, currency_snapshot,
                       net_ticket_count, net_ticket_sales, settled_prizes, required_platform_retention
                from session_metrics
                """ + orderBy(page) + """
                limit :limit offset :offset
                """, pagedParameters, (result, rowNumber) -> new AdminGamePerformanceSessionResponse(
                result.getLong("id"),
                result.getString("room_name"),
                result.getString("session_name"),
                result.getString("state"),
                result.getTimestamp("started_at").toInstant(),
                result.getString("currency_snapshot"),
                result.getLong("net_ticket_count"),
                amount(result, "net_ticket_sales"),
                amount(result, "settled_prizes"),
                amount(result, "required_platform_retention")));
        List<AdminGamePerformanceCurrencyTotals> totals = jdbc.query(SESSION_METRICS + """
                select currency_snapshot,
                       coalesce(sum(net_ticket_count), 0) as net_ticket_count,
                       coalesce(sum(net_ticket_sales), 0.00) as net_ticket_sales,
                       coalesce(sum(settled_prizes), 0.00) as settled_prizes,
                       coalesce(sum(required_platform_retention), 0.00) as required_platform_retention
                from session_metrics
                group by currency_snapshot
                order by currency_snapshot
                """, parameters, (result, rowNumber) -> new AdminGamePerformanceCurrencyTotals(
                result.getString("currency_snapshot"),
                result.getLong("net_ticket_count"),
                amount(result, "net_ticket_sales"),
                amount(result, "settled_prizes"),
                amount(result, "required_platform_retention")));

        PageImpl<AdminGamePerformanceSessionResponse> resultPage =
                new PageImpl<>(rows, page, total == null ? 0 : total);
        return new AdminGamePerformanceReportResponse(
                resultPage.getContent(),
                resultPage.getNumber(),
                resultPage.getSize(),
                resultPage.getTotalElements(),
                resultPage.getTotalPages(),
                resultPage.isFirst(),
                resultPage.isLast(),
                totals);
    }

    private PageRequest boundedPage(Pageable pageable) {
        if (pageable == null || pageable.isUnpaged()) return PageRequest.of(0, MAX_PAGE_SIZE);
        int page = Math.max(0, pageable.getPageNumber());
        int size = Math.max(1, Math.min(MAX_PAGE_SIZE, pageable.getPageSize()));
        return PageRequest.of(page, size, pageable.getSort());
    }

    private String orderBy(PageRequest page) {
        if (page.getSort().isUnsorted()) return " order by started_at desc, id desc ";
        List<String> terms = page.getSort().stream().map(order -> {
            String column = switch (order.getProperty()) {
                case "startedAt" -> "started_at";
                case "currency" -> "currency_snapshot";
                default -> throw new BadRequestException("INVALID_REPORT_SORT", "Unsupported report sort column");
            };
            return column + (order.isAscending() ? " asc" : " desc");
        }).toList();
        return " order by " + String.join(", ", terms) + ", id desc ";
    }

    private String normalizeCurrency(String currency) {
        if (currency == null || currency.isBlank()) return null;
        String normalized = currency.trim().toUpperCase(Locale.ROOT);
        if (!normalized.matches("[A-Z]{3}")) {
            throw new BadRequestException("INVALID_REPORT_CURRENCY", "Currency must be a three-letter code");
        }
        return normalized;
    }

    private static String amount(ResultSet result, String column) throws SQLException {
        return result.getBigDecimal(column).setScale(2, RoundingMode.UNNECESSARY).toPlainString();
    }
}
