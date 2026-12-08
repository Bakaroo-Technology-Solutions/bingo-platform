package com.bakaroo.bingo.backend.feature.game.dto;

import com.bakaroo.bingo.backend.feature.game.entity.GameSessionState;
import com.bakaroo.bingo.backend.feature.game.entity.BingoPatternType;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Future;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import java.math.BigDecimal;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;

public record GameSessionUpdateRequest(
        @NotBlank @Size(max = 120) String sessionName,
        @NotNull @Future Instant scheduledStartAt,
        @NotNull GameSessionState state,
        List<@NotNull BingoPatternType> configuredPatterns,
        List<@NotNull @Valid BingoPrizeConfigRequest> configuredPrizes,
        @DecimalMin(value = "0.01") @Digits(integer = 17, fraction = 2) BigDecimal ticketPrice,
        @Pattern(regexp = "^[A-Z]{3}$") String currency,
        @Min(1) Integer sessionCapacity,
        @Min(1) Integer maxTicketsPerPlayer,
        Boolean ticketSalesCloseOnSessionStart,
        Boolean allowMultipleWinnersPerPrize,
        @DecimalMin(value = "0.00") @DecimalMax(value = "100.00") @Digits(integer = 3, fraction = 2) BigDecimal prizePercentage,
        @NotNull Long version) {

    public GameSessionUpdateRequest(String sessionName, Instant scheduledStartAt, GameSessionState state,
            List<BingoPatternType> configuredPatterns, List<BingoPrizeConfigRequest> configuredPrizes,
            BigDecimal ticketPrice, String currency, Integer sessionCapacity, Integer maxTicketsPerPlayer,
            Boolean ticketSalesCloseOnSessionStart, Boolean allowMultipleWinnersPerPrize, Long version) {
        this(sessionName, scheduledStartAt, state, configuredPatterns, configuredPrizes, ticketPrice, currency,
                sessionCapacity, maxTicketsPerPlayer, ticketSalesCloseOnSessionStart, allowMultipleWinnersPerPrize,
                null, version);
    }
}
