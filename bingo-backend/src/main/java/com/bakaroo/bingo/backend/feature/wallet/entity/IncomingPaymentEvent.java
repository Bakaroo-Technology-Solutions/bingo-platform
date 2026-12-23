package com.bakaroo.bingo.backend.feature.wallet.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;

/** Minimal parsed SMS evidence. Full payer phones are fingerprints; only masked projections are stored. */
@Entity
@Table(name = "payment_gateway_events")
public class IncomingPaymentEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "event_identifier", nullable = false, length = 36, unique = true)
    private String eventIdentifier;

    @Column(name = "gateway_device_id", nullable = false)
    private Long gatewayDeviceId;

    @Column(name = "payment_provider", nullable = false, length = 32)
    private String paymentProvider;

    @Column(name = "receiving_bank_account_id", nullable = false)
    private Long receivingBankAccountId;

    @Column(name = "provider_transaction_reference", length = 120)
    private String providerTransactionReference;

    @Column(name = "normalized_transaction_reference", length = 120)
    private String normalizedTransactionReference;

    @Column(name = "event_kind", nullable = false, length = 20)
    private String eventKind;

    @Column(name = "transaction_direction", nullable = false, length = 12)
    private String transactionDirection;

    @Column(name = "amount", precision = 19, scale = 2)
    private BigDecimal amount;

    @Column(name = "currency", length = 3)
    private String currency;

    @Column(name = "payer_phone_fingerprint", length = 64)
    private String payerPhoneFingerprint;

    @Column(name = "payer_phone_masked", length = 40)
    private String payerPhoneMasked;

    @Column(name = "payer_phone_fingerprint_key_id", length = 40)
    private String payerPhoneFingerprintKeyId;

    @Column(name = "payer_phone_fingerprint_expires_at")
    private Instant payerPhoneFingerprintExpiresAt;

    @Column(name = "provider_transaction_at")
    private Instant providerTransactionAt;

    @Column(name = "sms_received_at")
    private Instant smsReceivedAt;

    @Column(name = "backend_received_at", nullable = false)
    private Instant backendReceivedAt;

    @Column(name = "ingestion_status", nullable = false, length = 20)
    private String ingestionStatus;

    @Column(name = "parsing_status", nullable = false, length = 20)
    private String parsingStatus;

    @Column(name = "matching_status", nullable = false, length = 20)
    private String matchingStatus;

    @Column(name = "verification_status", nullable = false, length = 20)
    private String verificationStatus;

    @Column(name = "settlement_status", nullable = false, length = 20)
    private String settlementStatus;

    @Column(name = "exception_code", length = 64)
    private String exceptionCode;

    @Column(name = "message_fingerprint", length = 64)
    private String messageFingerprint;

    @Column(name = "parser_version", length = 40)
    private String parserVersion;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected IncomingPaymentEvent() {
    }

    public Long getId() { return id; }
    public String getEventIdentifier() { return eventIdentifier; }
    public Long getGatewayDeviceId() { return gatewayDeviceId; }
    public String getPaymentProvider() { return paymentProvider; }
    public Long getReceivingBankAccountId() { return receivingBankAccountId; }
    public String getProviderTransactionReference() { return providerTransactionReference; }
    public String getNormalizedTransactionReference() { return normalizedTransactionReference; }
    public String getEventKind() { return eventKind; }
    public String getTransactionDirection() { return transactionDirection; }
    public BigDecimal getAmount() { return amount; }
    public String getCurrency() { return currency; }
    public String getPayerPhoneFingerprint() { return payerPhoneFingerprint; }
    public String getPayerPhoneMasked() { return payerPhoneMasked; }
    public String getPayerPhoneFingerprintKeyId() { return payerPhoneFingerprintKeyId; }
    public Instant getPayerPhoneFingerprintExpiresAt() { return payerPhoneFingerprintExpiresAt; }
    public Instant getProviderTransactionAt() { return providerTransactionAt; }
    public Instant getSmsReceivedAt() { return smsReceivedAt; }
    public Instant getBackendReceivedAt() { return backendReceivedAt; }
    public String getIngestionStatus() { return ingestionStatus; }
    public String getParsingStatus() { return parsingStatus; }
    public String getMatchingStatus() { return matchingStatus; }
    public String getVerificationStatus() { return verificationStatus; }
    public String getSettlementStatus() { return settlementStatus; }
    public String getExceptionCode() { return exceptionCode; }
    public String getMessageFingerprint() { return messageFingerprint; }
    public String getParserVersion() { return parserVersion; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
