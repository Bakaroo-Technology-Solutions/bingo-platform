package com.bakaroo.bingo.backend.feature.game.dto;

import com.bakaroo.bingo.backend.feature.game.entity.BingoPatternType;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.math.BigDecimal;
import java.util.List;

public record BingoRoomRequest(
        @NotBlank String name,
        String description,
        @NotNull @DecimalMin(value = "0.01", inclusive = true) @Digits(integer = 17, fraction = 2) BigDecimal ticketPrice,
        @NotBlank @Pattern(regexp = "^[A-Z]{3}$") String currency,
        @NotBlank String timezone,
        @NotBlank String scheduleRule,
        @Min(1) int sessionCapacity,
        @Min(1) int maxTicketsPerPlayer,
        boolean ticketSalesCloseOnSessionStart,
        boolean allowMultipleWinnersPerPrize,
        boolean active,
        @NotEmpty @Valid List<@NotNull BingoPatternType> configuredPatterns,
        @NotEmpty @Valid List<@NotNull BingoPrizeConfigRequest> configuredPrizes,
        @DecimalMin(value = "0.00") @DecimalMax(value = "100.00") @Digits(integer = 3, fraction = 2) BigDecimal prizePercentage,
        Long version) {

    public BingoRoomRequest(String name, String description, BigDecimal ticketPrice, String currency, String timezone,
            String scheduleRule, int sessionCapacity, int maxTicketsPerPlayer, boolean ticketSalesCloseOnSessionStart,
            boolean allowMultipleWinnersPerPrize, boolean active, List<BingoPatternType> configuredPatterns,
            List<BingoPrizeConfigRequest> configuredPrizes, Long version) {
        this(name, description, ticketPrice, currency, timezone, scheduleRule, sessionCapacity, maxTicketsPerPlayer,
                ticketSalesCloseOnSessionStart, allowMultipleWinnersPerPrize, active, configuredPatterns,
                configuredPrizes, BigDecimal.ZERO, version);
    }
}
