package com.bakaroo.bingo.backend.feature.wallet.service;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(prefix = "app.payment-gateway", name = "matching-recovery-enabled",
        havingValue = "true", matchIfMissing = true)
public class PaymentGatewayMatchingRecoveryJob {
    private final PaymentGatewayReconciliationService reconciliation;

    public PaymentGatewayMatchingRecoveryJob(PaymentGatewayReconciliationService reconciliation) {
        this.reconciliation = reconciliation;
    }

    @Scheduled(fixedDelayString = "${app.payment-gateway.matching-poll-delay:5000}",
            initialDelayString = "${app.payment-gateway.matching-initial-delay:5000}")
    public void recoverPendingMatches() {
        reconciliation.runScheduledMatching();
    }
}
