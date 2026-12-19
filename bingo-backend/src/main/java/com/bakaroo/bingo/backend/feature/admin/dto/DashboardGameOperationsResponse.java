package com.bakaroo.bingo.backend.feature.admin.dto;

import java.time.Instant;
import java.util.List;

public record DashboardGameOperationsResponse(
        Instant generatedAt,
        String businessTimezone,
        long activeSessions,
        long upcomingSessions,
        long sessionsAwaitingSettlement,
        long sessionsWithOpenTicketSales,
        long sessionsCompletedToday,
        long sessionsCancelledToday,
        long ticketsSoldToday,
        List<DashboardGameSessionResponse> liveSessions,
        List<DashboardGameSessionResponse> upcomingSessionList) {
}
