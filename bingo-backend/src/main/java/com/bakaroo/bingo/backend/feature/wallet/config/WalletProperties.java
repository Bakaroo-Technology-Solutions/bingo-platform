package com.bakaroo.bingo.backend.feature.wallet.config;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.AssertTrue;
import java.math.BigDecimal;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.ConstructorBinding;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties(prefix = "app.wallet")
public record WalletProperties(
        @NotBlank String currency,
        @NotNull @DecimalMin("0.000001") @DecimalMax("9999999999999.999999")
        @Digits(integer = 13, fraction = 6) BigDecimal depositConversionRate,
        @NotBlank String paymentProviderName,
        String businessAccount,
        @NotBlank String paymentInstructions,
        @NotNull @DecimalMin("0.01") @DecimalMax("99999999999999999.99") @Digits(integer = 17, fraction = 2)
        BigDecimal depositMaximumAmount,
        @NotNull @DecimalMin("0.01") @DecimalMax("99999999999999999.99") @Digits(integer = 17, fraction = 2)
        @DefaultValue("500.00") BigDecimal withdrawalMinimumAmount,
        @NotNull @DecimalMin("0.01") @DecimalMax("99999999999999999.99") @Digits(integer = 17, fraction = 2)
        @DefaultValue("100000.00") BigDecimal withdrawalMaximumAmount,
        @NotNull @DecimalMin("0.01") @DecimalMax("99999999999999999.99") @Digits(integer = 17, fraction = 2)
        @DefaultValue("10000.00") BigDecimal withdrawalDailyAmountLimit,
        @NotNull @jakarta.validation.constraints.Min(1) @jakarta.validation.constraints.Max(1000)
        @DefaultValue("5") Integer withdrawalDailyRequestLimit) {

    @ConstructorBinding
    public WalletProperties {
    }

    public WalletProperties(String currency, BigDecimal depositConversionRate, String paymentProviderName,
            String businessAccount, String paymentInstructions) {
        this(currency, depositConversionRate, paymentProviderName, businessAccount, paymentInstructions,
                new BigDecimal("10000.00"), new BigDecimal("500.00"), new BigDecimal("100000.00"), new BigDecimal("10000.00"), 5);
    }

    public WalletProperties(String currency, BigDecimal depositConversionRate, String paymentProviderName,
            String businessAccount, String paymentInstructions, BigDecimal depositMaximumAmount) {
        this(currency, depositConversionRate, paymentProviderName, businessAccount, paymentInstructions,
                depositMaximumAmount, new BigDecimal("500.00"), new BigDecimal("100000.00"), new BigDecimal("10000.00"), 5);
    }

    public WalletProperties(String currency, BigDecimal depositConversionRate, String paymentProviderName,
            String businessAccount, String paymentInstructions, BigDecimal depositMaximumAmount,
            BigDecimal withdrawalMinimumAmount, BigDecimal withdrawalMaximumAmount) {
        this(currency, depositConversionRate, paymentProviderName, businessAccount, paymentInstructions,
                depositMaximumAmount, withdrawalMinimumAmount, withdrawalMaximumAmount, new BigDecimal("10000.00"), 5);
    }

    @AssertTrue(message = "Deposit conversion is supported only at a 1:1 cash-to-credit rate")
    public boolean isDepositConversionRateSupported() {
        return depositConversionRate != null && BigDecimal.ONE.compareTo(depositConversionRate) == 0;
    }

    @AssertTrue(message = "Withdrawal maximum must be greater than or equal to its minimum")
    public boolean isWithdrawalRangeSupported() {
        return withdrawalMinimumAmount != null && withdrawalMaximumAmount != null
                && withdrawalMinimumAmount.compareTo(withdrawalMaximumAmount) <= 0;
    }
}
