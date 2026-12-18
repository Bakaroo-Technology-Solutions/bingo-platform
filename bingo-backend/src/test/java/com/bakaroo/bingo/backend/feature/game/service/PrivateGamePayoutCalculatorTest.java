package com.bakaroo.bingo.backend.feature.game.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.bakaroo.bingo.backend.common.exception.ConflictException;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class PrivateGamePayoutCalculatorTest {
  @Test
  void capsWinnerPoolAtPercentageAndRetainsMinimumPlatformFee() {
    BigDecimal pool =
        PrivateGamePayoutCalculator.calculate(
            new BigDecimal("100.00"),
            new BigDecimal("80.00"),
            new BigDecimal("30.00"),
            1000,
            BigDecimal.ZERO,
            2);

    assertThat(pool).isEqualByComparingTo("70.00");
  }

  @Test
  void rejectsSalesThatCannotPayEveryPotentialTiedWinner() {
    assertThatThrownBy(
            () ->
                PrivateGamePayoutCalculator.calculate(
                    new BigDecimal("5.01"),
                    new BigDecimal("80.00"),
                    new BigDecimal("5.00"),
                    1000,
                    BigDecimal.ZERO,
                    2))
        .isInstanceOf(ConflictException.class)
        .hasMessageContaining("too low");
  }
}
