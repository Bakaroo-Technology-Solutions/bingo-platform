package com.bakaroo.bingo.backend.feature.admin.service;

import com.bakaroo.bingo.backend.feature.admin.dto.DashboardGameOperationsResponse;
import com.bakaroo.bingo.backend.feature.admin.dto.DashboardGameSessionResponse;
import com.bakaroo.bingo.backend.feature.game.entity.GameSession;
import com.bakaroo.bingo.backend.feature.game.entity.GameSessionState;
import com.bakaroo.bingo.backend.feature.game.repository.DrawEventRepository;
import com.bakaroo.bingo.backend.feature.game.repository.GameSessionRepository;
import com.bakaroo.bingo.backend.feature.game.repository.TicketRepository;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class DashboardGameOperationsService {
    private static final ZoneId BUSINESS_ZONE = ZoneId.of("Africa/Addis_Ababa");
    private static final List<GameSessionState> ACTIVE_STATES = List.of(GameSessionState.STARTED, GameSessionState.DRAWING);
    private static final List<GameSessionState> UPCOMING_STATES = List.of(GameSessionState.DRAFT, GameSessionState.OPEN);
    private static final List<GameSessionState> COMPLETED_STATES = List.of(GameSessionState.CLOSED, GameSessionState.SETTLED);
    private static final int PREVIEW_LIMIT = 5;

    private final GameSessionRepository sessions;
    private final TicketRepository tickets;
    private final DrawEventRepository draws;

    public DashboardGameOperationsService(GameSessionRepository sessions, TicketRepository tickets,
            DrawEventRepository draws) {
        this.sessions = sessions;
        this.tickets = tickets;
        this.draws = draws;
    }

    @Transactional(readOnly = true)
    public DashboardGameOperationsResponse get() {
        return at(Instant.now());
    }

    DashboardGameOperationsResponse at(Instant now) {
        LocalDate businessDate = now.atZone(BUSINESS_ZONE).toLocalDate();
        Instant from = businessDate.atStartOfDay(BUSINESS_ZONE).toInstant();
        Instant to = businessDate.plusDays(1).atStartOfDay(BUSINESS_ZONE).toInstant();
        var limit = PageRequest.of(0, PREVIEW_LIMIT);
        List<GameSession> live = sessions.findDashboardLiveSessions(ACTIVE_STATES, limit);
        List<GameSession> upcoming = sessions.findDashboardUpcomingSessions(UPCOMING_STATES, now, limit);
        List<GameSession> preview = new ArrayList<>(live);
        preview.addAll(upcoming);
        List<Long> ids = preview.stream().map(GameSession::getId).distinct().toList();
        Map<Long, Long> ticketCounts = ids.isEmpty() ? Map.of() : counts(tickets.countBySessionIds(ids));
        Map<Long, Long> drawCounts = ids.isEmpty() ? Map.of() : counts(draws.countBySessionIds(ids));

        return new DashboardGameOperationsResponse(now, BUSINESS_ZONE.getId(),
                sessions.countByStateIn(ACTIVE_STATES),
                sessions.countByStateInAndScheduledStartAtGreaterThan(UPCOMING_STATES, now),
                sessions.countByState(GameSessionState.CLOSED),
                sessions.countSessionsWithOpenTicketSales(now),
                sessions.countByStateInAndEndedAtGreaterThanEqualAndEndedAtLessThan(COMPLETED_STATES, from, to),
                sessions.countByStateInAndEndedAtGreaterThanEqualAndEndedAtLessThan(
                        List.of(GameSessionState.CANCELLED), from, to),
                tickets.countByPurchasedAtGreaterThanEqualAndPurchasedAtLessThan(from, to),
                live.stream().map(session -> toResponse(session, ticketCounts, drawCounts, now)).toList(),
                upcoming.stream().map(session -> toResponse(session, ticketCounts, drawCounts, now)).toList());
    }

    private Map<Long, Long> counts(List<Object[]> rows) {
        Map<Long, Long> result = new HashMap<>();
        for (Object[] row : rows) {
            result.put(((Number) row[0]).longValue(), ((Number) row[1]).longValue());
        }
        return result;
    }

    private DashboardGameSessionResponse toResponse(GameSession session, Map<Long, Long> ticketCounts,
            Map<Long, Long> drawCounts, Instant now) {
        long ticketCount = ticketCounts.getOrDefault(session.getId(), 0L);
        String salesStatus = ticketSalesStatus(session, ticketCount, now);
        return new DashboardGameSessionResponse(session.getId(), session.getSessionName(), session.getRoom().getName(),
                session.getState(), session.getScheduledStartAt(), session.getStartedAt(),
                session.getTicketPriceSnapshot(), session.getCurrencySnapshot(), ticketCount,
                session.getSessionCapacitySnapshot(), drawCounts.getOrDefault(session.getId(), 0L), salesStatus);
    }

    private String ticketSalesStatus(GameSession session, long ticketCount, Instant now) {
        if (session.getState() == GameSessionState.DRAFT) return "NOT_OPEN";
        if (session.getState() != GameSessionState.OPEN || session.getStartedAt() != null
                || !session.getRoom().isActive()
                || (session.isTicketSalesCloseOnSessionStart() && !now.isBefore(session.getScheduledStartAt()))) return "CLOSED";
        return ticketCount >= session.getSessionCapacitySnapshot() ? "SOLD_OUT" : "OPEN";
    }
}
