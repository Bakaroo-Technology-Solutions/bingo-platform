package com.bakaroo.bingo.backend.feature.wallet.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/** Uniquely selected candidate; this records association, not payment verification. */
@Entity
@Table(name = "deposit_payment_match_selections")
public class DepositPaymentMatchSelection {

    @Id
    @Column(name = "deposit_claim_id")
    private Long depositClaimId;

    @Column(name = "payment_event_id", nullable = false, unique = true)
    private Long paymentEventId;

    @Column(name = "matching_result", nullable = false, length = 24)
    private String matchingResult;

    @Column(name = "selected_at", nullable = false)
    private Instant selectedAt;

    @Column(name = "selected_by_user_id")
    private Long selectedByUserId;

    @Column(name = "selected_by_system", length = 80)
    private String selectedBySystem;

    @Column(name = "selection_reason", nullable = false, length = 500)
    private String selectionReason;

    protected DepositPaymentMatchSelection() {
    }

    public Long getDepositClaimId() { return depositClaimId; }
    public Long getPaymentEventId() { return paymentEventId; }
    public String getMatchingResult() { return matchingResult; }
    public Instant getSelectedAt() { return selectedAt; }
    public Long getSelectedByUserId() { return selectedByUserId; }
    public String getSelectedBySystem() { return selectedBySystem; }
    public String getSelectionReason() { return selectionReason; }
}
