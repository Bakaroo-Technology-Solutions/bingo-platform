package com.bakaroo.bingo.backend.feature.wallet.entity;

import com.bakaroo.bingo.backend.feature.user.entity.User;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.math.BigDecimal;
import java.time.Instant;

@Entity
@Table(name = "deposit_claims", uniqueConstraints = @UniqueConstraint(
        name = "uk_deposit_claims_provider_reference",
        columnNames = {"payment_provider", "normalized_payment_reference"}))
public class DepositClaim {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "player_id", nullable = false)
    private User player;

    @Column(name = "receiving_bank_account_id")
    private Long receivingBankAccountId;

    @Column(name = "payment_provider", nullable = false, length = 32)
    private String paymentProvider = "TELEBIRR";

    @Column(name = "submitted_cash_amount", nullable = false, precision = 19, scale = 2)
    private BigDecimal submittedCashAmount;

    @Column(name = "currency", nullable = false, length = 3)
    private String currency;

    @Column(name = "conversion_rate_snapshot", nullable = false, precision = 19, scale = 6)
    private BigDecimal conversionRateSnapshot;

    @Column(name = "calculated_credit_amount", nullable = false, precision = 19, scale = 2)
    private BigDecimal calculatedCreditAmount;

    @Column(name = "normalized_telebirr_reference", length = 120)
    private String normalizedTelebirrReference;

    @Column(name = "normalized_payment_reference", nullable = false, length = 120)
    private String normalizedPaymentReference;

    @Column(name = "payer_phone_fingerprint", length = 64)
    private String payerPhoneFingerprint;

    @Column(name = "payer_phone_fingerprint_key_id", length = 40)
    private String payerPhoneFingerprintKeyId;

    @Column(name = "payer_phone_fingerprint_expires_at")
    private Instant payerPhoneFingerprintExpiresAt;

    @Column(name = "recipient_account_suffix", length = 4)
    private String recipientAccountSuffix;

    @Column(name = "player_transaction_at")
    private Instant playerTransactionAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 40)
    private DepositClaimStatus status;

    @Enumerated(EnumType.STRING)
    @Column(name = "verification_mode", nullable = false, length = 24)
    private DepositVerificationMode verificationMode = DepositVerificationMode.MANUAL;

    @Enumerated(EnumType.STRING)
    @Column(name = "submission_method", nullable = false, length = 16)
    private DepositSubmissionMethod submissionMethod = DepositSubmissionMethod.MANUAL;

    @Column(name = "submitted_at", nullable = false)
    private Instant submittedAt;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "reviewed_by_user_id")
    private User reviewedBy;

    @Column(name = "reviewed_at")
    private Instant reviewedAt;

    @Column(name = "review_note", length = 500)
    private String reviewNote;

    @Column(name = "approval_payment_reference", length = 120)
    private String approvalPaymentReference;

    @Enumerated(EnumType.STRING)
    @Column(name = "approval_reason", length = 64)
    private DepositApprovalReason approvalReason;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "approval_maker_user_id")
    private User approvalMaker;

    @Column(name = "approval_submitted_at")
    private Instant approvalSubmittedAt;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "verified_by_user_id")
    private User verifiedBy;

    @Column(name = "verified_at")
    private Instant verifiedAt;

    @Column(name = "operation_id", nullable = false, length = 36)
    private String operationId;

    protected DepositClaim() {
    }

    public static DepositClaim create(User player,
            BigDecimal submittedCashAmount,
            String currency,
            BigDecimal conversionRateSnapshot,
            BigDecimal calculatedCreditAmount,
            String normalizedTelebirrReference,
            String operationId,
            Instant submittedAt,
            Long receivingBankAccountId) {
        return create(player, submittedCashAmount, currency, conversionRateSnapshot, calculatedCreditAmount,
                normalizedTelebirrReference, operationId, submittedAt, receivingBankAccountId, null, null, null);
    }

    public static DepositClaim create(User player,
            BigDecimal submittedCashAmount,
            String currency,
            BigDecimal conversionRateSnapshot,
            BigDecimal calculatedCreditAmount,
            String normalizedTelebirrReference,
            String operationId,
            Instant submittedAt,
            Long receivingBankAccountId,
            String payerPhoneFingerprint,
            String payerPhoneFingerprintKeyId,
            Instant payerPhoneFingerprintExpiresAt) {
        return create(player, submittedCashAmount, currency, conversionRateSnapshot, calculatedCreditAmount,
                normalizedTelebirrReference, operationId, submittedAt, receivingBankAccountId,
                payerPhoneFingerprint, payerPhoneFingerprintKeyId, payerPhoneFingerprintExpiresAt, null, null);
    }

    public static DepositClaim create(User player,
            BigDecimal submittedCashAmount,
            String currency,
            BigDecimal conversionRateSnapshot,
            BigDecimal calculatedCreditAmount,
            String normalizedTelebirrReference,
            String operationId,
            Instant submittedAt,
            Long receivingBankAccountId,
            String payerPhoneFingerprint,
            String payerPhoneFingerprintKeyId,
            Instant payerPhoneFingerprintExpiresAt,
            String recipientAccountSuffix,
            Instant playerTransactionAt) {
        DepositClaim claim = new DepositClaim();
        claim.player = player;
        claim.receivingBankAccountId = receivingBankAccountId;
        claim.submittedCashAmount = submittedCashAmount;
        claim.currency = currency;
        claim.conversionRateSnapshot = conversionRateSnapshot;
        claim.calculatedCreditAmount = calculatedCreditAmount;
        claim.normalizedTelebirrReference = normalizedTelebirrReference;
        claim.normalizedPaymentReference = normalizedTelebirrReference;
        claim.payerPhoneFingerprint = payerPhoneFingerprint;
        claim.payerPhoneFingerprintKeyId = payerPhoneFingerprintKeyId;
        claim.payerPhoneFingerprintExpiresAt = payerPhoneFingerprintExpiresAt;
        claim.recipientAccountSuffix = recipientAccountSuffix;
        claim.playerTransactionAt = playerTransactionAt;
        claim.status = DepositClaimStatus.PENDING;
        claim.verificationMode = DepositVerificationMode.MANUAL;
        claim.operationId = operationId;
        claim.submittedAt = submittedAt;
        return claim;
    }

    public static DepositClaim create(User player, BigDecimal submittedCashAmount, String currency,
            BigDecimal conversionRateSnapshot, BigDecimal calculatedCreditAmount,
            String normalizedTelebirrReference, String operationId, Instant submittedAt) {
        return create(player, submittedCashAmount, currency, conversionRateSnapshot, calculatedCreditAmount,
                normalizedTelebirrReference, operationId, submittedAt, null);
    }

    public Long getId() {
        return id;
    }

    public User getPlayer() {
        return player;
    }

    public Long getReceivingBankAccountId() {
        return receivingBankAccountId;
    }

    public void setReceivingBankAccountId(Long receivingBankAccountId) {
        this.receivingBankAccountId = receivingBankAccountId;
    }

    public BigDecimal getSubmittedCashAmount() {
        return submittedCashAmount;
    }

    public String getCurrency() {
        return currency;
    }

    public BigDecimal getConversionRateSnapshot() {
        return conversionRateSnapshot;
    }

    public BigDecimal getCalculatedCreditAmount() {
        return calculatedCreditAmount;
    }

    public String getNormalizedTelebirrReference() {
        return normalizedTelebirrReference;
    }

    public String getPaymentProvider() {
        return paymentProvider;
    }

    public String getNormalizedPaymentReference() {
        return normalizedPaymentReference;
    }

    public void setPaymentIdentity(String paymentProvider, String normalizedPaymentReference) {
        if (paymentProvider == null || paymentProvider.isBlank()
                || normalizedPaymentReference == null || normalizedPaymentReference.isBlank()) {
            throw new IllegalArgumentException("Payment provider and normalized reference are required");
        }
        this.paymentProvider = paymentProvider;
        this.normalizedPaymentReference = normalizedPaymentReference;
        this.normalizedTelebirrReference = "TELEBIRR".equals(paymentProvider)
                ? normalizedPaymentReference : null;
    }

    public String getPayerPhoneFingerprint() {
        return payerPhoneFingerprint;
    }

    public String getPayerPhoneFingerprintKeyId() {
        return payerPhoneFingerprintKeyId;
    }

    public Instant getPayerPhoneFingerprintExpiresAt() {
        return payerPhoneFingerprintExpiresAt;
    }

    public String getRecipientAccountSuffix() {
        return recipientAccountSuffix;
    }

    public Instant getPlayerTransactionAt() {
        return playerTransactionAt;
    }

    public DepositClaimStatus getStatus() {
        return status;
    }

    public DepositVerificationMode getVerificationMode() {
        return verificationMode;
    }

    public DepositSubmissionMethod getSubmissionMethod() {
        return submissionMethod;
    }

    public void setSubmissionMethod(DepositSubmissionMethod submissionMethod) {
        this.submissionMethod = submissionMethod == null ? DepositSubmissionMethod.MANUAL : submissionMethod;
    }

    public void setVerificationMode(DepositVerificationMode verificationMode) {
        this.verificationMode = verificationMode;
    }

    public void setStatus(DepositClaimStatus status) {
        this.status = status;
    }

    public Instant getSubmittedAt() {
        return submittedAt;
    }

    public User getReviewedBy() {
        return reviewedBy;
    }

    public void setReviewedBy(User reviewedBy) {
        this.reviewedBy = reviewedBy;
    }

    public Instant getReviewedAt() {
        return reviewedAt;
    }

    public void setReviewedAt(Instant reviewedAt) {
        this.reviewedAt = reviewedAt;
    }

    public String getReviewNote() {
        return reviewNote;
    }

    public void setReviewNote(String reviewNote) {
        this.reviewNote = reviewNote;
    }

    public String getApprovalPaymentReference() {
        return approvalPaymentReference;
    }

    public DepositApprovalReason getApprovalReason() {
        return approvalReason;
    }

    public User getApprovalMaker() {
        return approvalMaker;
    }

    public Instant getApprovalSubmittedAt() {
        return approvalSubmittedAt;
    }

    public void submitApproval(User maker, String paymentReference, DepositApprovalReason reason, Instant submittedAt) {
        approvalMaker = maker;
        approvalPaymentReference = paymentReference;
        approvalReason = reason;
        approvalSubmittedAt = submittedAt;
        status = DepositClaimStatus.COMPLETION_PENDING;
        reviewedBy = null;
        reviewedAt = null;
        reviewNote = null;
    }

    public void confirmApproval(User checker, Instant reviewedAt) {
        status = DepositClaimStatus.APPROVED;
        reviewedBy = checker;
        this.reviewedAt = reviewedAt;
        reviewNote = null;
    }

    public void reject(User reviewer, String reason, Instant reviewedAt) {
        status = DepositClaimStatus.REJECTED;
        reviewedBy = reviewer;
        this.reviewedAt = reviewedAt;
        reviewNote = reason;
    }

    public String getOperationId() {
        return operationId;
    }

    public User getVerifiedBy() {
        return verifiedBy;
    }

    public void setVerifiedBy(User verifiedBy) {
        this.verifiedBy = verifiedBy;
    }

    public Instant getVerifiedAt() {
        return verifiedAt;
    }

    public void setVerifiedAt(Instant verifiedAt) {
        this.verifiedAt = verifiedAt;
    }
}
