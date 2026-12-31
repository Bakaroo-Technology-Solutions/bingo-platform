package com.bakaroo.bingo.backend.feature.wallet.service;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(
        name = { "app.jobs.enabled", "spring.task.scheduling.enabled",
                "app.payment-gateway.financial-reconciliation-enabled" },
        havingValue = "true",
        matchIfMissing = true)
public class PaymentGatewayDailyReconciliationJob {
    private final PaymentGatewayReconciliationService reconciliation;

    public PaymentGatewayDailyReconciliationJob(PaymentGatewayReconciliationService reconciliation) {
        this.reconciliation = reconciliation;
    }

    @Scheduled(fixedDelayString = "${app.payment-gateway.financial-reconciliation-delay:86400000}",
            initialDelayString = "${app.payment-gateway.financial-reconciliation-initial-delay:30000}")
    public void generatePreviousBusinessDayReport() {
        reconciliation.runScheduledDailyReport();
    }
}
