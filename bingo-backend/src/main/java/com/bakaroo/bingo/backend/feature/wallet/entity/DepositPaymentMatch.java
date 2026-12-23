package com.bakaroo.bingo.backend.feature.wallet.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/** Candidate association between an existing deposit and untrusted payment evidence. */
@Entity
@Table(name = "deposit_payment_matches")
public class DepositPaymentMatch {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "deposit_claim_id", nullable = false)
    private Long depositClaimId;

    @Column(name = "payment_event_id", nullable = false)
    private Long paymentEventId;

    @Column(name = "matching_result", nullable = false, length = 24)
    private String matchingResult;

    @Column(name = "matching_failure_reason", length = 64)
    private String matchingFailureReason;

    @Column(name = "matched_at", nullable = false)
    private Instant matchedAt;

    @Column(name = "verification_evidence_reference", length = 120)
    private String verificationEvidenceReference;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected DepositPaymentMatch() {
    }

    public Long getId() { return id; }
    public Long getDepositClaimId() { return depositClaimId; }
    public Long getPaymentEventId() { return paymentEventId; }
    public String getMatchingResult() { return matchingResult; }
    public String getMatchingFailureReason() { return matchingFailureReason; }
    public Instant getMatchedAt() { return matchedAt; }
    public String getVerificationEvidenceReference() { return verificationEvidenceReference; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
