package com.bakaroo.bingo.backend.feature.accounting.dto;

/** Monetary values are decimal strings so JSON consumers never lose cents to floating-point conversion. */
public record DashboardFinancialMetric(long count, String amount) { }
