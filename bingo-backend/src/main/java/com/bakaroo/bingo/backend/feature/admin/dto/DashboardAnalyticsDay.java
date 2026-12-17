package com.bakaroo.bingo.backend.feature.admin.dto;

import java.time.LocalDate;

/** Null values mean a source did not provide a metric; zero means an observed empty day. */
public record DashboardAnalyticsDay(LocalDate date, Long newRegistrations, Long participatingPlayers,
        Long sessionsCompleted, Long ticketsSold) { }
