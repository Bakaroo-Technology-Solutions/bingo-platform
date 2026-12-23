package com.bakaroo.bingo.backend.feature.wallet.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/** Registered SMS gateway device metadata. Credential secrets are never stored here. */
@Entity
@Table(name = "payment_gateway_devices")
public class PaymentGatewayDevice {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "device_identifier", nullable = false, length = 100, unique = true)
    private String deviceIdentifier;

    @Column(name = "display_name", nullable = false, length = 120)
    private String displayName;

    @Column(name = "payment_provider", nullable = false, length = 32)
    private String paymentProvider;

    @Column(name = "receiving_bank_account_id", nullable = false)
    private Long receivingBankAccountId;

    @Column(name = "assignment_version", nullable = false)
    private Integer assignmentVersion;

    @Column(name = "receiving_subscription_id")
    private Long receivingSubscriptionId;

    @Column(name = "single_sim_authorized", nullable = false)
    private Boolean singleSimAuthorized;

    @Column(name = "status", nullable = false, length = 20)
    private String status;

    @Column(name = "application_version", length = 40)
    private String applicationVersion;

    @Column(name = "last_heartbeat_at")
    private Instant lastHeartbeatAt;

    @Column(name = "last_successful_event_delivery_at")
    private Instant lastSuccessfulEventDeliveryAt;

    @Column(name = "pending_event_count", nullable = false)
    private Integer pendingEventCount;

    @Column(name = "registered_at", nullable = false)
    private Instant registeredAt;

    @Column(name = "revoked_at")
    private Instant revokedAt;

    @Column(name = "credential_type", length = 32)
    private String credentialType;

    @Column(name = "credential_key_id", length = 120)
    private String credentialKeyId;

    @Column(name = "credential_public_key")
    private byte[] credentialPublicKey;

    @Column(name = "credential_generation", nullable = false)
    private Integer credentialGeneration;

    @Column(name = "credential_fingerprint", length = 64, unique = true)
    private String credentialFingerprint;

    @Column(name = "registered_by_user_id")
    private Long registeredByUserId;

    @Column(name = "revoked_by_user_id")
    private Long revokedByUserId;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected PaymentGatewayDevice() {
    }

    public Long getId() { return id; }
    public String getDeviceIdentifier() { return deviceIdentifier; }
    public String getDisplayName() { return displayName; }
    public String getPaymentProvider() { return paymentProvider; }
    public Long getReceivingBankAccountId() { return receivingBankAccountId; }
    public Integer getAssignmentVersion() { return assignmentVersion; }
    public Long getReceivingSubscriptionId() { return receivingSubscriptionId; }
    public Boolean getSingleSimAuthorized() { return singleSimAuthorized; }
    public String getStatus() { return status; }
    public String getApplicationVersion() { return applicationVersion; }
    public Instant getLastHeartbeatAt() { return lastHeartbeatAt; }
    public Instant getLastSuccessfulEventDeliveryAt() { return lastSuccessfulEventDeliveryAt; }
    public Integer getPendingEventCount() { return pendingEventCount; }
    public Instant getRegisteredAt() { return registeredAt; }
    public Instant getRevokedAt() { return revokedAt; }
    public String getCredentialType() { return credentialType; }
    public String getCredentialKeyId() { return credentialKeyId; }
    public byte[] getCredentialPublicKey() { return credentialPublicKey == null ? null : credentialPublicKey.clone(); }
    public Integer getCredentialGeneration() { return credentialGeneration; }
    public String getCredentialFingerprint() { return credentialFingerprint; }
    public Long getRegisteredByUserId() { return registeredByUserId; }
    public Long getRevokedByUserId() { return revokedByUserId; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
