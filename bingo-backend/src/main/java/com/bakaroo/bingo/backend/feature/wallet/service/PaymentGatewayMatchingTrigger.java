package com.bakaroo.bingo.backend.feature.wallet.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Component
public class PaymentGatewayMatchingTrigger {
    private static final Logger log = LoggerFactory.getLogger(PaymentGatewayMatchingTrigger.class);
    private final PaymentGatewayMatchingProcessor processor;

    public PaymentGatewayMatchingTrigger(PaymentGatewayMatchingProcessor processor) {
        this.processor = processor;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onAccepted(PaymentGatewayEventAccepted event) {
        process(event.outboxId(), Long.toString(event.eventId()));
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onDepositSubmitted(PaymentGatewayDepositSubmitted event) {
        try {
            for (Long outboxId : processor.requeueCompletedUnmatchedForClaim(event.depositClaimId())) {
                process(outboxId, "deposit:" + event.depositClaimId());
            }
        } catch (RuntimeException failure) {
            log.warn("Deposit payment matching trigger failed for claim {}", event.depositClaimId());
        }
    }

    private void process(Long outboxId, String correlation) {
        try {
            processor.process(outboxId);
        } catch (RuntimeException failure) {
            try {
                processor.scheduleRetry(outboxId);
            } catch (RuntimeException retryFailure) {
                log.warn("Payment gateway matching retry could not be scheduled for {}", correlation);
            }
            log.warn("Payment gateway matching deferred for {}", correlation);
        }
    }
}
