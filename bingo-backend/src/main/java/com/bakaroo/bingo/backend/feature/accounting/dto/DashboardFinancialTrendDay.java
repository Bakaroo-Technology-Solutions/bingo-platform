package com.bakaroo.bingo.backend.feature.accounting.dto;

import java.time.LocalDate;

public record DashboardFinancialTrendDay(LocalDate date, String verifiedDeposits,
        String completedWithdrawals, String ticketSales, String prizesPaid) { }
