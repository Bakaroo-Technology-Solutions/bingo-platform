package com.bakaroo.bingo.backend.feature.game.service;

import com.bakaroo.bingo.backend.common.exception.ConflictException;
import java.math.BigDecimal;
import java.math.RoundingMode;

final class PrivateGamePayoutCalculator {
  private PrivateGamePayoutCalculator() {}

  static BigDecimal calculate(
      BigDecimal ticketSales,
      BigDecimal payoutPercentage,
      BigDecimal minimumPlatformFee,
      int minimumHouseMarginBps,
      BigDecimal costReserve,
      long potentialWinners) {
    BigDecimal percentagePool =
        ticketSales
            .multiply(payoutPercentage)
            .divide(BigDecimal.valueOf(100), 2, RoundingMode.FLOOR);
    BigDecimal percentageRetention =
        ticketSales
            .multiply(BigDecimal.valueOf(minimumHouseMarginBps))
            .divide(BigDecimal.valueOf(10000), 2, RoundingMode.CEILING);
    BigDecimal requiredRetention = percentageRetention.max(minimumPlatformFee);
    BigDecimal available =
        ticketSales
            .subtract(requiredRetention)
            .subtract(costReserve)
            .max(BigDecimal.ZERO);
    BigDecimal prizePool = percentagePool.min(available).setScale(2, RoundingMode.FLOOR);
    BigDecimal minimumPool = BigDecimal.valueOf(potentialWinners, 2);
    if (prizePool.compareTo(minimumPool) < 0) {
      throw new ConflictException(
          "PRIVATE_GAME_PRIZE_POOL_TOO_SMALL",
          "Ticket sales are too low to cover the minimum platform fee and a valid prize");
    }
    return prizePool;
  }
}
