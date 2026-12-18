package com.bakaroo.bingo.backend.config;

import com.bakaroo.bingo.backend.feature.wallet.config.WalletProperties;
import com.bakaroo.bingo.backend.feature.wallet.payment.ConfiguredPaymentProvider;
import com.bakaroo.bingo.backend.feature.wallet.payment.PaymentProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class WalletPaymentConfiguration {

    @Bean
    PaymentProvider paymentProvider(WalletProperties walletProperties) {
        return new ConfiguredPaymentProvider(walletProperties);
    }
}
