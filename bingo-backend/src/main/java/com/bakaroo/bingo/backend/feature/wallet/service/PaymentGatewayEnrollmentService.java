package com.bakaroo.bingo.backend.feature.wallet.service;

import com.bakaroo.bingo.backend.common.exception.BadRequestException;
import com.bakaroo.bingo.backend.common.exception.ConflictException;
import com.bakaroo.bingo.backend.common.exception.NotFoundException;
import com.bakaroo.bingo.backend.feature.auth.service.BingoUserPrincipal;
import com.bakaroo.bingo.backend.feature.user.entity.User;
import com.bakaroo.bingo.backend.feature.user.entity.UserRole;
import com.bakaroo.bingo.backend.feature.wallet.dto.PaymentGatewayDeviceResponse;
import com.bakaroo.bingo.backend.feature.wallet.dto.PaymentGatewayHealthSettingsResponse;
import com.bakaroo.bingo.backend.feature.wallet.dto.PaymentGatewayAssignmentRequest;
import com.bakaroo.bingo.backend.feature.wallet.dto.PaymentGatewayEnrollmentRequest;
import com.bakaroo.bingo.backend.feature.wallet.dto.PaymentGatewayEnrollmentResponse;
import com.bakaroo.bingo.backend.feature.wallet.dto.PaymentGatewayInvitationRequest;
import com.bakaroo.bingo.backend.feature.wallet.dto.PaymentGatewayInvitationResponse;
import com.bakaroo.bingo.backend.feature.wallet.security.GatewayDevicePrincipal;
import java.security.AlgorithmParameters;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.ECParameterSpec;
import java.security.spec.X509EncodedKeySpec;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PaymentGatewayEnrollmentService {
    private static final Duration INVITATION_LIFETIME = Duration.ofMinutes(10);
    private final JdbcTemplate jdbc;
    private final PaymentGatewayHealthSettingsService healthSettings;
    private final PaymentGatewayHealthPolicy healthPolicy;
    private final SecureRandom secureRandom = new SecureRandom();

    public PaymentGatewayEnrollmentService(JdbcTemplate jdbc, PaymentGatewayHealthSettingsService healthSettings,
            PaymentGatewayHealthPolicy healthPolicy) {
        this.jdbc = jdbc;
        this.healthSettings = healthSettings;
        this.healthPolicy = healthPolicy;
    }

    @Transactional
    public PaymentGatewayInvitationResponse makeInvitation(
            BingoUserPrincipal principal,
            PaymentGatewayInvitationRequest request) {
        User actor = requireAdmin(principal);
        requireSimAssignment(request.receivingSubscriptionId(), request.singleSimAuthorized());
        ReceivingAccount account = jdbc.query("""
                select bank_name, currency, active, player_deposits_enabled
                from deposit_receiving_bank_accounts
                where id=?
                """, result -> result.next()
                ? new ReceivingAccount(result.getString("bank_name"), result.getString("currency"),
                        result.getBoolean("active"), result.getBoolean("player_deposits_enabled"))
                : null, request.receivingBankAccountId());
        if (account == null) {
            throw new NotFoundException("DEPOSIT_BANK_ACCOUNT_NOT_FOUND", "Receiving account not found");
        }
        if (!account.active() || !account.playerDepositsEnabled() || !"ETB".equals(account.currency())
                || !"TELEBIRR".equalsIgnoreCase(account.bankName())) {
            throw new ConflictException("GATEWAY_ACCOUNT_NOT_ELIGIBLE",
                    "The selected active Telebirr receiving account cannot enroll a gateway");
        }

        byte[] rawToken = new byte[32];
        secureRandom.nextBytes(rawToken);
        String enrollmentToken = Base64.getUrlEncoder().withoutPadding().encodeToString(rawToken);
        String tokenHash = sha256(rawToken);
        String invitationId = UUID.randomUUID().toString();
        Instant now = Instant.now();
        Instant expiresAt = now.plus(INVITATION_LIFETIME);
        jdbc.update("""
                insert into payment_gateway_enrollment_invitations
                    (invitation_identifier, token_hash, payment_provider, display_name, receiving_bank_account_id,
                     receiving_subscription_id, single_sim_authorized, expires_at, created_by_user_id, created_at)
                values (?, ?, 'TELEBIRR', ?, ?, ?, ?, ?, ?, ?)
                """, invitationId, tokenHash, request.displayName().trim(), request.receivingBankAccountId(),
                request.receivingSubscriptionId(), request.singleSimAuthorized(),
                Timestamp.from(expiresAt), actor.getId(), Timestamp.from(now));
        writeAudit(null, actor.getId(), null, "INVITATION_CREATED", "TELEBIRR",
                request.receivingBankAccountId(), null,
                "{\"invitationIdentifier\":\"" + invitationId + "\",\"receivingSubscriptionId\":"
                        + request.receivingSubscriptionId() + ",\"singleSimAuthorized\":"
                        + request.singleSimAuthorized() + "}", now);
        return new PaymentGatewayInvitationResponse(invitationId, enrollmentToken, "TELEBIRR",
                request.receivingBankAccountId(), expiresAt, request.displayName().trim(),
                request.receivingSubscriptionId(), request.singleSimAuthorized());
    }

    @Transactional
    public PaymentGatewayEnrollmentResponse completeEnrollment(PaymentGatewayEnrollmentRequest request) {
        byte[] rawToken;
        try {
            rawToken = Base64.getUrlDecoder().decode(request.enrollmentToken());
        } catch (IllegalArgumentException invalidToken) {
            throw invalidInvitation();
        }
        if (rawToken.length != 32) {
            throw invalidInvitation();
        }

        Instant now = Instant.now();
        Invitation invitation = jdbc.query("""
                    select id, invitation_identifier, payment_provider, display_name, receiving_bank_account_id,
                           receiving_subscription_id, single_sim_authorized, created_by_user_id, expires_at, used_at
                    from payment_gateway_enrollment_invitations
                    where token_hash=?
                    for update
                    """, result -> result.next()
                    ? new Invitation(result.getLong("id"), result.getString("invitation_identifier"),
                            result.getString("payment_provider"), result.getString("display_name"),
                            result.getLong("receiving_bank_account_id"),
                            result.getObject("receiving_subscription_id", Long.class),
                            result.getBoolean("single_sim_authorized"),
                            result.getLong("created_by_user_id"),
                            result.getTimestamp("expires_at").toInstant(),
                            result.getTimestamp("used_at") == null ? null : result.getTimestamp("used_at").toInstant())
                    : null, sha256(rawToken));
        if (invitation == null || invitation.usedAt() != null || !invitation.expiresAt().isAfter(now)) {
            throw invalidInvitation();
        }
        String displayName = request.displayName().trim();
        if (invitation.displayName() != null && !invitation.displayName().equals(displayName)) {
            throw invalidInvitation();
        }
        ReceivingAccount account = jdbc.query("""
                select bank_name, currency, active, player_deposits_enabled
                from deposit_receiving_bank_accounts
                where id=?
                for update
                """, result -> result.next()
                ? new ReceivingAccount(result.getString("bank_name"), result.getString("currency"),
                        result.getBoolean("active"), result.getBoolean("player_deposits_enabled"))
                : null, invitation.receivingBankAccountId());
        if (account == null || !account.active() || !account.playerDepositsEnabled()
                || !"ETB".equals(account.currency())
                || !"TELEBIRR".equalsIgnoreCase(account.bankName())) {
            throw invalidInvitation();
        }

        byte[] publicKey = decodeAndValidateP256(request.publicKeyBase64());
        String keyId = PaymentGatewayRequestAuthenticationService.fingerprint(publicKey);
        String deviceIdentifier = UUID.randomUUID().toString();
        Long deviceId;
        try {
            jdbc.update("""
                    insert into payment_gateway_devices
                        (device_identifier, display_name, payment_provider, receiving_bank_account_id,
                         assignment_version, receiving_subscription_id, single_sim_authorized, status,
                         application_version, registered_at, credential_type, credential_key_id,
                         credential_fingerprint, credential_public_key, credential_generation,
                         registered_by_user_id, created_at, updated_at)
                    values (?, ?, ?, ?, 1, ?, ?, 'ACTIVE', ?, ?, 'EC_P256', ?, ?, ?, 1, ?, ?, ?)
                    """, deviceIdentifier, displayName, invitation.paymentProvider(),
                    invitation.receivingBankAccountId(), invitation.receivingSubscriptionId(),
                    invitation.singleSimAuthorized(), request.applicationVersion().trim(),
                    Timestamp.from(now), keyId, keyId, publicKey, invitation.createdByUserId(),
                    Timestamp.from(now), Timestamp.from(now));
            deviceId = jdbc.queryForObject("select last_insert_id()", Long.class);
        } catch (DuplicateKeyException duplicateCredential) {
            throw new ConflictException("GATEWAY_CREDENTIAL_ALREADY_REGISTERED",
                    "This device credential has already been registered");
        }

        int consumed = jdbc.update("""
                update payment_gateway_enrollment_invitations
                set used_at=?, used_by_device_id=?
                where id=? and used_at is null and expires_at>?
                """, Timestamp.from(now), deviceId, invitation.id(), Timestamp.from(now));
        if (consumed != 1) {
            throw invalidInvitation();
        }

        jdbc.update("""
                insert into payment_gateway_device_assignments
                    (device_id, assignment_version, payment_provider, receiving_bank_account_id,
                     receiving_subscription_id, single_sim_authorized, valid_from, changed_by_user_id, created_at)
                values (?, 1, ?, ?, ?, ?, ?, ?, ?)
                """, deviceId, invitation.paymentProvider(), invitation.receivingBankAccountId(),
                invitation.receivingSubscriptionId(), invitation.singleSimAuthorized(),
                Timestamp.from(now), invitation.createdByUserId(), Timestamp.from(now));

        writeAudit(deviceId, null, "GATEWAY_ENROLLMENT", "DEVICE_REGISTERED",
                invitation.paymentProvider(), invitation.receivingBankAccountId(), keyId,
                "{\"invitationIdentifier\":\"" + invitation.invitationIdentifier()
                        + "\",\"invitationCreatorUserId\":" + invitation.createdByUserId()
                        + ",\"assignmentVersion\":1,\"applicationVersion\":\""
                        + safeJson(request.applicationVersion()) + "\"}", now);
        return new PaymentGatewayEnrollmentResponse(deviceIdentifier, keyId,
                invitation.paymentProvider(), invitation.receivingBankAccountId(), 1,
                invitation.receivingSubscriptionId(), invitation.singleSimAuthorized(), "ACTIVE");
    }

    @Transactional(readOnly = true)
    public List<PaymentGatewayDeviceResponse> listDevices() {
        Instant now = Instant.now();
        PaymentGatewayHealthSettingsResponse settings = healthSettings.get();
        return jdbc.query("""
                select device_identifier, display_name, payment_provider, receiving_bank_account_id,
                       assignment_version, receiving_subscription_id, single_sim_authorized,
                       status, credential_type, credential_key_id, application_version, reported_parser_version,
                       last_heartbeat_at,
                       last_successful_event_delivery_at, pending_event_count, sms_permission_available,
                       registered_at, revoked_at
                from payment_gateway_devices
                order by registered_at desc, id desc
                """, (result, row) -> deviceResponse(result, settings, now));
    }

    @Transactional(readOnly = true)
    public PaymentGatewayDeviceResponse getDevice(String deviceIdentifier) {
        Instant now = Instant.now();
        PaymentGatewayHealthSettingsResponse settings = healthSettings.get();
        List<PaymentGatewayDeviceResponse> devices = jdbc.query("""
                select device_identifier, display_name, payment_provider, receiving_bank_account_id,
                       assignment_version, receiving_subscription_id, single_sim_authorized,
                       status, credential_type, credential_key_id, application_version, reported_parser_version,
                       last_heartbeat_at, last_successful_event_delivery_at, pending_event_count,
                       sms_permission_available, registered_at, revoked_at
                from payment_gateway_devices
                where device_identifier=?
                """, (result, row) -> deviceResponse(result, settings, now), deviceIdentifier);
        if (devices.isEmpty()) {
            throw new NotFoundException("GATEWAY_DEVICE_NOT_FOUND", "Payment gateway device not found");
        }
        return devices.get(0);
    }

    private PaymentGatewayDeviceResponse deviceResponse(ResultSet result,
            PaymentGatewayHealthSettingsResponse settings, Instant now) throws SQLException {
        Timestamp heartbeat = result.getTimestamp("last_heartbeat_at");
        Timestamp delivered = result.getTimestamp("last_successful_event_delivery_at");
        String status = result.getString("status");
        String key = result.getString("credential_key_id");
        return new PaymentGatewayDeviceResponse(
                result.getString("device_identifier"),
                result.getString("display_name"),
                result.getString("payment_provider"),
                result.getLong("receiving_bank_account_id"),
                result.getInt("assignment_version"),
                result.getObject("receiving_subscription_id", Long.class),
                result.getBoolean("single_sim_authorized"),
                status,
                key == null ? "NOT_ENROLLED" : ("REVOKED".equals(status) ? "REVOKED" : "ACTIVE"),
                healthPolicy.connectivity(status, heartbeat == null ? null : heartbeat.toInstant(), now,
                        settings.staleAfterMinutes(), settings.offlineAfterMinutes()),
                result.getString("application_version"),
                result.getString("reported_parser_version"),
                heartbeat == null ? null : heartbeat.toInstant(),
                delivered == null ? null : delivered.toInstant(),
                result.getInt("pending_event_count"),
                (Boolean) result.getObject("sms_permission_available"),
                result.getInt("pending_event_count") > 0 && (delivered == null
                        || delivered.toInstant().isBefore(now.minus(Duration.ofMinutes(
                                settings.uploadStalledAfterMinutes())))),
                result.getTimestamp("registered_at").toInstant(),
                result.getTimestamp("revoked_at") == null ? null : result.getTimestamp("revoked_at").toInstant());
    }

    @Transactional
    public void updateAssignment(
            BingoUserPrincipal principal,
            String deviceIdentifier,
            PaymentGatewayAssignmentRequest request) {
        User actor = requireAdmin(principal);
        requireSimAssignment(request.receivingSubscriptionId(), request.singleSimAuthorized());
        AssignmentForUpdate assignment = jdbc.query("""
                select id, payment_provider, receiving_bank_account_id, assignment_version, status
                from payment_gateway_devices
                where device_identifier=?
                for update
                """, result -> result.next()
                ? new AssignmentForUpdate(result.getLong("id"), result.getString("payment_provider"),
                        result.getLong("receiving_bank_account_id"), result.getInt("assignment_version"),
                        result.getString("status"))
                : null, deviceIdentifier);
        if (assignment == null) {
            throw new NotFoundException("GATEWAY_DEVICE_NOT_FOUND", "Payment gateway device not found");
        }
        if ("REVOKED".equals(assignment.status())) {
            throw new ConflictException("GATEWAY_DEVICE_REVOKED",
                    "A revoked device cannot receive a new assignment");
        }
        if (assignment.version() == Integer.MAX_VALUE) {
            throw new ConflictException("GATEWAY_ASSIGNMENT_VERSION_EXHAUSTED",
                    "The gateway assignment version cannot be incremented");
        }
        ReceivingAccount account = jdbc.query("""
                select bank_name, currency, active, player_deposits_enabled
                from deposit_receiving_bank_accounts
                where id=?
                for update
                """, result -> result.next()
                ? new ReceivingAccount(result.getString("bank_name"), result.getString("currency"),
                        result.getBoolean("active"), result.getBoolean("player_deposits_enabled"))
                : null, request.receivingBankAccountId());
        if (account == null) {
            throw new NotFoundException("DEPOSIT_BANK_ACCOUNT_NOT_FOUND", "Receiving account not found");
        }
        if (!account.active() || !account.playerDepositsEnabled() || !"ETB".equals(account.currency())
                || !"TELEBIRR".equalsIgnoreCase(account.bankName())) {
            throw new ConflictException("GATEWAY_ACCOUNT_NOT_ELIGIBLE",
                    "The selected active Telebirr receiving account cannot enroll a gateway");
        }
        int nextVersion = assignment.version() + 1;
        Instant now = Instant.now();
        int closed = jdbc.update("""
                update payment_gateway_device_assignments
                set valid_until=?
                where device_id=? and assignment_version=? and valid_until is null
                """, Timestamp.from(now), assignment.id(), assignment.version());
        if (closed != 1) {
            throw new ConflictException("GATEWAY_ASSIGNMENT_HISTORY_INVALID",
                    "The current gateway assignment could not be safely closed");
        }
        int deviceUpdated = jdbc.update("""
                update payment_gateway_devices
                set receiving_bank_account_id=?, payment_provider='TELEBIRR', assignment_version=?,
                    receiving_subscription_id=?, single_sim_authorized=?, updated_at=?
                where id=? and assignment_version=?
                """, request.receivingBankAccountId(), nextVersion, request.receivingSubscriptionId(),
                request.singleSimAuthorized(), Timestamp.from(now), assignment.id(), assignment.version());
        if (deviceUpdated != 1) {
            throw new ConflictException("GATEWAY_ASSIGNMENT_CONCURRENT_CHANGE",
                    "The gateway assignment changed before this update could be applied");
        }
        jdbc.update("""
                insert into payment_gateway_device_assignments
                    (device_id, assignment_version, payment_provider, receiving_bank_account_id,
                     receiving_subscription_id, single_sim_authorized, valid_from, changed_by_user_id, created_at)
                values (?, ?, 'TELEBIRR', ?, ?, ?, ?, ?, ?)
                """, assignment.id(), nextVersion, request.receivingBankAccountId(),
                request.receivingSubscriptionId(), request.singleSimAuthorized(),
                Timestamp.from(now), actor.getId(), Timestamp.from(now));
        writeAudit(assignment.id(), actor.getId(), null, "ACCOUNT_ASSIGNMENT_CHANGED",
                "TELEBIRR", request.receivingBankAccountId(), null,
                "{\"previousReceivingBankAccountId\":" + assignment.accountId()
                        + ",\"previousAssignmentVersion\":" + assignment.version()
                        + ",\"assignmentVersion\":" + nextVersion
                        + ",\"receivingSubscriptionId\":" + request.receivingSubscriptionId()
                        + ",\"singleSimAuthorized\":" + request.singleSimAuthorized()
                        + ",\"reason\":\"" + safeJson(request.reason().trim()) + "\"}", now);
    }

    @Transactional
    public void setDeviceStatus(
            BingoUserPrincipal principal,
            String deviceIdentifier,
            String requestedStatus,
            String reason) {
        User actor = requireAdmin(principal);
        if (reason == null || reason.isBlank() || reason.length() > 500) {
            throw new BadRequestException("GATEWAY_STATUS_REASON_REQUIRED",
                    "A status change reason is required and must be at most 500 characters");
        }
        if (!List.of("DISABLED", "ACTIVE", "REVOKED").contains(requestedStatus)) {
            throw new IllegalArgumentException("Unsupported gateway device status");
        }
        DeviceForAudit device = jdbc.query("""
                select id, payment_provider, receiving_bank_account_id, status, credential_key_id,
                       credential_public_key, previous_credential_key_id, previous_credential_expires_at
                from payment_gateway_devices
                where device_identifier=?
                for update
                """, result -> result.next()
                ? new DeviceForAudit(result.getLong("id"), result.getString("payment_provider"),
                        result.getLong("receiving_bank_account_id"), result.getString("status"),
                        result.getString("credential_key_id"), result.getBytes("credential_public_key"),
                        result.getString("previous_credential_key_id"),
                        result.getTimestamp("previous_credential_expires_at") == null ? null
                                : result.getTimestamp("previous_credential_expires_at").toInstant())
                : null, deviceIdentifier);
        if (device == null) {
            throw new NotFoundException("GATEWAY_DEVICE_NOT_FOUND", "Payment gateway device not found");
        }
        if ("REVOKED".equals(device.status()) && !"REVOKED".equals(requestedStatus)) {
            throw new ConflictException("GATEWAY_DEVICE_REVOKED", "A revoked device cannot be reactivated");
        }
        if (device.status().equals(requestedStatus)) {
            return;
        }
        Instant now = Instant.now();
        if ("REVOKED".equals(requestedStatus)) {
            jdbc.update("""
                    update payment_gateway_devices
                    set status='REVOKED', revoked_at=?, revoked_by_user_id=?, updated_at=?
                    where id=?
                    """, Timestamp.from(now), actor.getId(), Timestamp.from(now), device.id());
        } else {
            jdbc.update("""
                    update payment_gateway_devices
                    set status=?, updated_at=?
                    where id=?
                    """, requestedStatus, Timestamp.from(now), device.id());
        }
        String action = switch (requestedStatus) {
            case "DISABLED" -> "DEVICE_SUSPENDED";
            case "ACTIVE" -> "DEVICE_ACTIVATED";
            default -> "DEVICE_REVOKED";
        };
        writeAudit(device.id(), actor.getId(), null, action, device.provider(), device.accountId(),
                device.keyId(), "{\"previousStatus\":\"" + device.status()
                        + "\",\"reason\":\"" + safeJson(reason.trim()) + "\"}", now);
    }

    @Transactional
    public String replaceCredential(
            GatewayDevicePrincipal principal,
            String deviceIdentifier,
            String encodedPublicKey) {
        if (!principal.deviceIdentifier().equals(deviceIdentifier)) {
            throw new ConflictException("GATEWAY_DEVICE_SCOPE_MISMATCH", "Gateway device scope mismatch");
        }
        byte[] publicKey = decodeAndValidateP256(encodedPublicKey);
        String newKeyId = PaymentGatewayRequestAuthenticationService.fingerprint(publicKey);
        Instant now = Instant.now();
        DeviceForAudit device = jdbc.query("""
                select id, payment_provider, receiving_bank_account_id, status, credential_key_id,
                       credential_public_key, previous_credential_key_id, previous_credential_expires_at
                from payment_gateway_devices
                where device_identifier=?
                for update
                """, result -> result.next()
                ? new DeviceForAudit(result.getLong("id"), result.getString("payment_provider"),
                        result.getLong("receiving_bank_account_id"), result.getString("status"),
                        result.getString("credential_key_id"), result.getBytes("credential_public_key"),
                        result.getString("previous_credential_key_id"),
                        result.getTimestamp("previous_credential_expires_at") == null ? null
                                : result.getTimestamp("previous_credential_expires_at").toInstant())
                : null, deviceIdentifier);
        if (device == null || !"ACTIVE".equals(device.status())) {
            throw new ConflictException("GATEWAY_CREDENTIAL_STALE", "Gateway credential is no longer active");
        }
        if (!principal.authenticatedKeyId().equals(device.keyId())) {
            if (principal.authenticatedKeyId().equals(device.previousKeyId())
                    && device.previousExpiresAt() != null
                    && now.isBefore(device.previousExpiresAt())
                    && device.keyId().equals(newKeyId)) {
                return device.keyId();
            }
            throw new ConflictException("GATEWAY_CREDENTIAL_STALE",
                    "Gateway credential is no longer active");
        }
        if (principal.credentialKeyId().equals(newKeyId)) {
            throw new ConflictException("GATEWAY_CREDENTIAL_UNCHANGED", "A new device key is required");
        }
        try {
            jdbc.update("""
                    update payment_gateway_devices
                    set previous_credential_key_id=credential_key_id,
                        previous_credential_public_key=credential_public_key,
                        previous_credential_expires_at=?,
                        credential_key_id=?, credential_fingerprint=?, credential_public_key=?,
                        credential_generation=credential_generation + 1, updated_at=?
                    where id=? and credential_key_id=?
                    """, Timestamp.from(now.plus(Duration.ofMinutes(5))), newKeyId, newKeyId, publicKey,
                    Timestamp.from(now), device.id(), device.keyId());
        } catch (DuplicateKeyException duplicateCredential) {
            throw new ConflictException("GATEWAY_CREDENTIAL_ALREADY_REGISTERED",
                    "This device credential has already been registered");
        }
        writeAudit(device.id(), null, "GATEWAY_DEVICE", "CREDENTIAL_ROTATED",
                device.provider(), device.accountId(), newKeyId,
                "{\"previousFingerprint\":\"" + device.keyId() + "\"}", now);
        return newKeyId;
    }

    private User requireAdmin(BingoUserPrincipal principal) {
        User actor = principal == null ? null : principal.getUser();
        if (actor == null || !actor.isActive() || !actor.hasRole(UserRole.ADMIN)) {
            throw new ConflictException("FINANCE_AUTHORIZATION_REQUIRED",
                    "An active Admin is required to manage payment gateway devices");
        }
        return actor;
    }

    private void requireSimAssignment(Long subscriptionId, boolean singleSimAuthorized) {
        if ((subscriptionId != null) == singleSimAuthorized) {
            throw new BadRequestException("GATEWAY_SIM_ASSIGNMENT_REQUIRED",
                    "Choose one receiving subscription ID or explicitly authorize a single-SIM device");
        }
    }

    private void writeAudit(Long deviceId, Long actorId, String actorSystem, String action, String provider,
            Long accountId, String fingerprint, String metadata, Instant occurredAt) {
        jdbc.update("""
                insert into payment_gateway_audit_events
                    (device_id, actor_user_id, actor_system, action, payment_provider, receiving_bank_account_id,
                     credential_fingerprint, occurred_at, metadata_json)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, deviceId, actorId, actorSystem, action, provider, accountId, fingerprint,
                Timestamp.from(occurredAt), metadata);
    }

    private byte[] decodeAndValidateP256(String encodedKey) {
        try {
            byte[] encoded = Base64.getDecoder().decode(encodedKey);
            if (encoded.length < 60 || encoded.length > 512) {
                throw new IllegalArgumentException();
            }
            var publicKey = KeyFactory.getInstance("EC").generatePublic(new X509EncodedKeySpec(encoded));
            if (!(publicKey instanceof ECPublicKey ecPublicKey)
                    || !isP256(ecPublicKey.getParams())) {
                throw new IllegalArgumentException();
            }
            return encoded;
        } catch (Exception invalidKey) {
            throw new BadRequestException("GATEWAY_PUBLIC_KEY_INVALID",
                    "A valid P-256 device public key is required");
        }
    }

    private boolean isP256(ECParameterSpec actual) throws Exception {
        AlgorithmParameters parameters = AlgorithmParameters.getInstance("EC");
        parameters.init(new ECGenParameterSpec("secp256r1"));
        ECParameterSpec expected = parameters.getParameterSpec(ECParameterSpec.class);
        return actual.getCurve().equals(expected.getCurve())
                && actual.getGenerator().equals(expected.getGenerator())
                && actual.getOrder().equals(expected.getOrder())
                && actual.getCofactor() == expected.getCofactor();
    }

    private ConflictException invalidInvitation() {
        return new ConflictException("GATEWAY_INVITATION_INVALID",
                "The enrollment invitation is invalid, expired or already used");
    }

    private String sha256(byte[] value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value));
        } catch (Exception unavailable) {
            throw new IllegalStateException("SHA-256 is unavailable", unavailable);
        }
    }

    private String safeJson(String value) {
        return value.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    private record ReceivingAccount(String bankName, String currency, boolean active,
            boolean playerDepositsEnabled) {
    }

    private record Invitation(long id, String invitationIdentifier, String paymentProvider, String displayName,
            long receivingBankAccountId, Long receivingSubscriptionId, boolean singleSimAuthorized,
            Long createdByUserId, Instant expiresAt, Instant usedAt) {
    }

    private record DeviceForAudit(Long id, String provider, Long accountId, String status, String keyId,
            byte[] publicKey, String previousKeyId, Instant previousExpiresAt) {
    }

    private record AssignmentForUpdate(
            Long id,
            String provider,
            Long accountId,
            int version,
            String status) {
    }
}
