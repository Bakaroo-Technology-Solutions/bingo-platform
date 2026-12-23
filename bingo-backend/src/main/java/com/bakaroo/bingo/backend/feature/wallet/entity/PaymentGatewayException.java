package com.bakaroo.bingo.backend.feature.wallet.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/** Sanitized gateway/deposit exception; never contains message text or credentials. */
@Entity
@Table(name = "payment_gateway_exceptions")
public class PaymentGatewayException {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "payment_event_id", nullable = false)
    private Long paymentEventId;

    @Column(name = "deposit_claim_id")
    private Long depositClaimId;

    @Column(name = "exception_code", nullable = false, length = 64)
    private String exceptionCode;

    @Column(name = "status", nullable = false, length = 16)
    private String status;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "resolved_at")
    private Instant resolvedAt;

    @Column(name = "resolved_by_user_id")
    private Long resolvedByUserId;

    protected PaymentGatewayException() {
    }

    public Long getId() { return id; }
    public Long getPaymentEventId() { return paymentEventId; }
    public Long getDepositClaimId() { return depositClaimId; }
    public String getExceptionCode() { return exceptionCode; }
    public String getStatus() { return status; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getResolvedAt() { return resolvedAt; }
    public Long getResolvedByUserId() { return resolvedByUserId; }
}
