package com.bakaroo.bingo.backend.feature.wallet.service;

import com.bakaroo.bingo.backend.common.exception.BadRequestException;
import com.bakaroo.bingo.backend.common.exception.ConflictException;
import com.bakaroo.bingo.backend.common.exception.NotFoundException;
import com.bakaroo.bingo.backend.feature.auth.service.BingoUserPrincipal;
import com.bakaroo.bingo.backend.feature.auth.service.TransactionalStaffAuthorizationService;
import com.bakaroo.bingo.backend.feature.auth.permission.StaffPermission;
import com.bakaroo.bingo.backend.feature.user.entity.User;
import com.bakaroo.bingo.backend.feature.wallet.dto.PaymentGatewayDeviceResponse;
import com.bakaroo.bingo.backend.feature.wallet.dto.PaymentGatewayHealthSettingsResponse;
import com.bakaroo.bingo.backend.feature.wallet.dto.PaymentGatewayAssignmentRequest;
import com.bakaroo.bingo.backend.feature.wallet.dto.PaymentGatewayEnrollmentRequest;
import com.bakaroo.bingo.backend.feature.wallet.dto.PaymentGatewayEnrollmentResponse;
import com.bakaroo.bingo.backend.feature.wallet.dto.PaymentGatewayInvitationRequest;
import com.bakaroo.bingo.backend.feature.wallet.dto.PaymentGatewayInvitationResponse;
import com.bakaroo.bingo.backend.feature.wallet.dto.PaymentGatewayInvitationRecoveryResponse;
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
import java.nio.charset.StandardCharsets;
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
    private final PaymentGatewayProviderCatalogService providerCatalog;
    private final TransactionalStaffAuthorizationService staffAuthorization;
    private final SecureRandom secureRandom = new SecureRandom();

    public PaymentGatewayEnrollmentService(JdbcTemplate jdbc, PaymentGatewayHealthSettingsService healthSettings,
            PaymentGatewayHealthPolicy healthPolicy, PaymentGatewayProviderCatalogService providerCatalog,
            TransactionalStaffAuthorizationService staffAuthorization) {
        this.jdbc = jdbc;
        this.healthSettings = healthSettings;
        this.healthPolicy = healthPolicy;
        this.providerCatalog = providerCatalog;
        this.staffAuthorization = staffAuthorization;
    }

    @Transactional
    public PaymentGatewayInvitationResponse makeInvitation(
            BingoUserPrincipal principal,
            PaymentGatewayInvitationRequest request,
            String idempotencyKey) {
        User actor = requirePermission(principal, StaffPermission.GATEWAY_DEVICE_ENROLL);
        String key = normalizeIdempotencyKey(idempotencyKey);
        String requestKeyHash = sha256(key.getBytes(StandardCharsets.UTF_8));
        String requestFingerprint = invitationFingerprint(request);
        InvitationRequest existingRequest = invitationRequest(actor.getId(), requestKeyHash);
        if (existingRequest != null) {
            if (!existingRequest.requestFingerprint().equals(requestFingerprint)) {
                throw new ConflictException("GATEWAY_INVITATION_IDEMPOTENCY_CONFLICT",
                        "This idempotency key was already used for a different invitation request");
            }
            throw new ConflictException("GATEWAY_INVITATION_ALREADY_CREATED",
                    "An invitation was already created for this request. Check its recovery status.");
        }
        requireSimAssignment(request.receivingSubscriptionId(), request.singleSimAuthorized());
        ReceivingAccount account = jdbc.query("""
                select payment_provider_code, currency, active, player_deposits_enabled,
                       gateway_assignment_enabled
                from deposit_receiving_bank_accounts
                where id=?
                """, result -> result.next()
                ? new ReceivingAccount(result.getString("payment_provider_code"), result.getString("currency"),
                        result.getBoolean("active"), result.getBoolean("player_deposits_enabled"),
                        result.getBoolean("gateway_assignment_enabled"))
                : null, request.receivingBankAccountId());
        if (account == null) {
            throw new NotFoundException("DEPOSIT_BANK_ACCOUNT_NOT_FOUND", "Receiving account not found");
        }
        if (!PaymentGatewayProviderCatalog.supportsGatewayEnrollment(request.paymentProvider())
                || !providerCatalog.selectableForGatewayEnrollment(request.paymentProvider())
                || !account.active() || !account.playerDepositsEnabled() || !account.gatewayAssignmentEnabled()
                || !request.paymentProvider().equals(account.providerCode())
                || !"ETB".equals(account.currency())) {
            throw new ConflictException("GATEWAY_ACCOUNT_NOT_ELIGIBLE",
                    "The selected receiving account is not eligible for this implemented payment provider");
        }

        byte[] rawToken = new byte[32];
        secureRandom.nextBytes(rawToken);
        String enrollmentToken = Base64.getUrlEncoder().withoutPadding().encodeToString(rawToken);
        String tokenHash = sha256(rawToken);
        String invitationId = UUID.randomUUID().toString();
        Instant now = Instant.now();
        Instant expiresAt = now.plus(INVITATION_LIFETIME);
        try {
            jdbc.update("""
                insert into payment_gateway_enrollment_invitations
                    (invitation_identifier, token_hash, payment_provider, display_name, receiving_bank_account_id,
                     receiving_subscription_id, single_sim_authorized, expires_at, created_by_user_id, created_at,
                     request_key_hash, request_fingerprint)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, invitationId, tokenHash, request.paymentProvider(), request.displayName().trim(), request.receivingBankAccountId(),
                    request.receivingSubscriptionId(), request.singleSimAuthorized(),
                    Timestamp.from(expiresAt), actor.getId(), Timestamp.from(now), requestKeyHash, requestFingerprint);
        } catch (DuplicateKeyException duplicate) {
            InvitationRequest concurrentRequest = invitationRequest(actor.getId(), requestKeyHash);
            if (concurrentRequest == null) {
                throw duplicate;
            }
            if (!concurrentRequest.requestFingerprint().equals(requestFingerprint)) {
                throw new ConflictException("GATEWAY_INVITATION_IDEMPOTENCY_CONFLICT",
                        "This idempotency key was already used for a different invitation request");
            }
            throw new ConflictException("GATEWAY_INVITATION_ALREADY_CREATED",
                    "An invitation was already created for this request. Check its recovery status.");
        }
        writeAudit(null, actor.getId(), null, "INVITATION_CREATED", request.paymentProvider(),
                request.receivingBankAccountId(), null,
                "{\"invitationIdentifier\":\"" + invitationId + "\",\"receivingSubscriptionId\":"
                        + request.receivingSubscriptionId() + ",\"singleSimAuthorized\":"
                        + request.singleSimAuthorized() + "}", now);
        return new PaymentGatewayInvitationResponse(invitationId, enrollmentToken, request.paymentProvider(),
                request.receivingBankAccountId(), expiresAt, request.displayName().trim(),
                request.receivingSubscriptionId(), request.singleSimAuthorized());
    }

    // Permission checks lock the current user row, so this transaction cannot be read-only.
    @Transactional
    public PaymentGatewayInvitationRecoveryResponse recoverInvitation(
            BingoUserPrincipal principal, String idempotencyKey) {
        User actor = requirePermission(principal, StaffPermission.GATEWAY_DEVICE_ENROLL);
        String keyHash = sha256(normalizeIdempotencyKey(idempotencyKey).getBytes(StandardCharsets.UTF_8));
        List<PaymentGatewayInvitationRecoveryResponse> invitations = jdbc.query("""
                select i.invitation_identifier, i.display_name, i.receiving_bank_account_id,
                       i.expires_at, i.used_at, d.device_identifier
                from payment_gateway_enrollment_invitations i
                left join payment_gateway_devices d on d.id=i.used_by_device_id
                where i.created_by_user_id=? and i.request_key_hash=?
                """, (row, index) -> {
            Timestamp usedAt = row.getTimestamp("used_at");
            Timestamp expiresAt = row.getTimestamp("expires_at");
            String status = usedAt != null ? "ENROLLED"
                    : expiresAt.toInstant().isAfter(Instant.now()) ? "PENDING" : "EXPIRED";
            return new PaymentGatewayInvitationRecoveryResponse(status,
                    row.getString("invitation_identifier"), row.getString("display_name"),
                    row.getLong("receiving_bank_account_id"), expiresAt.toInstant(),
                    usedAt == null ? null : usedAt.toInstant(), row.getString("device_identifier"));
        }, actor.getId(), keyHash);
        return invitations.isEmpty() ? PaymentGatewayInvitationRecoveryResponse.notFound() : invitations.getFirst();
    }

    @Transactional
    public PaymentGatewayInvitationResponse replaceInvitation(
            BingoUserPrincipal principal, String invitationIdentifier, String idempotencyKey) {
        User actor = requirePermission(principal, StaffPermission.GATEWAY_DEVICE_ENROLL);
        String key = normalizeIdempotencyKey(idempotencyKey);
        List<ReplaceableInvitation> invitations = jdbc.query("""
                select id, display_name, payment_provider, receiving_bank_account_id,
                       receiving_subscription_id, single_sim_authorized, used_at
                from payment_gateway_enrollment_invitations
                where invitation_identifier=? and created_by_user_id=?
                for update
                """, (row, index) -> new ReplaceableInvitation(row.getLong("id"),
                row.getString("display_name"), row.getString("payment_provider"),
                row.getLong("receiving_bank_account_id"),
                row.getObject("receiving_subscription_id", Long.class),
                row.getBoolean("single_sim_authorized"),
                row.getTimestamp("used_at") == null ? null : row.getTimestamp("used_at").toInstant()),
                invitationIdentifier, actor.getId());
        if (invitations.isEmpty()) {
            throw new NotFoundException("GATEWAY_INVITATION_NOT_FOUND", "Enrollment invitation not found");
        }
        ReplaceableInvitation current = invitations.getFirst();
        if (current.usedAt() != null) {
            throw new ConflictException("GATEWAY_INVITATION_ALREADY_ENROLLED",
                    "An enrolled invitation cannot be replaced");
        }
        Instant now = Instant.now();
        int expired = jdbc.update("""
                update payment_gateway_enrollment_invitations
                set expires_at=?
                where id=? and used_at is null
                """, Timestamp.from(now), current.id());
        if (expired != 1) {
            throw new ConflictException("GATEWAY_INVITATION_ALREADY_ENROLLED",
                    "The invitation changed while it was being replaced");
        }
        writeAudit(null, actor.getId(), null, "INVITATION_REPLACED", current.paymentProvider(),
                current.receivingBankAccountId(), null,
                "{\"invitationIdentifier\":\"" + safeJson(invitationIdentifier) + "\"}", now);
        return makeInvitation(principal, new PaymentGatewayInvitationRequest(
                current.displayName(), current.receivingBankAccountId(), current.paymentProvider(),
                current.receivingSubscriptionId(), current.singleSimAuthorized()), key);
    }

    private InvitationRequest invitationRequest(Long actorId, String requestKeyHash) {
        List<InvitationRequest> requests = jdbc.query("""
                select request_fingerprint
                from payment_gateway_enrollment_invitations
                where created_by_user_id=? and request_key_hash=?
                """, (row, index) -> new InvitationRequest(row.getString("request_fingerprint")),
                actorId, requestKeyHash);
        return requests.isEmpty() ? null : requests.getFirst();
    }

    private String normalizeIdempotencyKey(String idempotencyKey) {
        if (idempotencyKey == null || idempotencyKey.isBlank() || idempotencyKey.length() > 200) {
            throw new BadRequestException("GATEWAY_INVITATION_IDEMPOTENCY_KEY_INVALID",
                    "A valid invitation request idempotency key is required");
        }
        return idempotencyKey.trim();
    }

    private String invitationFingerprint(PaymentGatewayInvitationRequest request) {
        String displayName = request.displayName().trim();
        String fingerprintInput = displayName.length() + ":" + displayName
                + ":" + request.receivingBankAccountId()
                + ":" + request.paymentProvider()
                + ":" + request.receivingSubscriptionId()
                + ":" + request.singleSimAuthorized();
        return sha256(fingerprintInput.getBytes(StandardCharsets.UTF_8));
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
                           receiving_subscription_id, single_sim_authorized, created_by_user_id, expires_at, used_at,
                           used_by_device_id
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
                            result.getTimestamp("used_at") == null ? null : result.getTimestamp("used_at").toInstant(),
                            result.getObject("used_by_device_id", Long.class))
                    : null, sha256(rawToken));
        if (invitation == null) {
            throw invalidInvitation();
        }
        String displayName = request.displayName().trim();
        if (invitation.displayName() != null && !invitation.displayName().equals(displayName)) {
            throw invalidInvitation();
        }
        byte[] publicKey = decodeAndValidateP256(request.publicKeyBase64());
        String keyId = PaymentGatewayRequestAuthenticationService.fingerprint(publicKey);
        if (invitation.usedAt() != null) {
            return recoverConsumedInvitation(invitation, displayName, publicKey, keyId, now);
        }
        if (!invitation.expiresAt().isAfter(now)) {
            throw invalidInvitation();
        }
        ReceivingAccount account = jdbc.query("""
                select payment_provider_code, currency, active, player_deposits_enabled,
                       gateway_assignment_enabled
                from deposit_receiving_bank_accounts
                where id=?
                for update
                """, result -> result.next()
                ? new ReceivingAccount(result.getString("payment_provider_code"), result.getString("currency"),
                        result.getBoolean("active"), result.getBoolean("player_deposits_enabled"),
                        result.getBoolean("gateway_assignment_enabled"))
                : null, invitation.receivingBankAccountId());
        if (!PaymentGatewayProviderCatalog.supportsGatewayEnrollment(invitation.paymentProvider())
                || account == null || !account.active() || !account.playerDepositsEnabled()
                || !account.gatewayAssignmentEnabled()
                || !"ETB".equals(account.currency())
                || !invitation.paymentProvider().equals(account.providerCode())) {
            throw invalidInvitation();
        }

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

    private PaymentGatewayEnrollmentResponse recoverConsumedInvitation(
            Invitation invitation, String displayName, byte[] publicKey, String keyId, Instant now) {
        if (invitation.usedByDeviceId() == null) {
            throw invalidInvitation();
        }
        List<RecoveredDevice> devices = jdbc.query("""
                select device_identifier, display_name, payment_provider, receiving_bank_account_id,
                       assignment_version, receiving_subscription_id, single_sim_authorized, status,
                       credential_key_id, credential_public_key
                from payment_gateway_devices
                where id=?
                for update
                """, (result, row) -> new RecoveredDevice(
                result.getString("device_identifier"),
                result.getString("display_name"),
                result.getString("payment_provider"),
                result.getLong("receiving_bank_account_id"),
                result.getInt("assignment_version"),
                result.getObject("receiving_subscription_id", Long.class),
                result.getBoolean("single_sim_authorized"),
                result.getString("status"),
                result.getString("credential_key_id"),
                result.getBytes("credential_public_key")), invitation.usedByDeviceId());
        if (devices.isEmpty()) {
            throw invalidInvitation();
        }
        RecoveredDevice device = devices.getFirst();
        if (!device.displayName().equals(displayName)
                || !device.paymentProvider().equals(invitation.paymentProvider())
                || device.receivingBankAccountId() != invitation.receivingBankAccountId()
                || !keyId.equals(device.credentialKeyId())
                || device.credentialPublicKey() == null
                || !MessageDigest.isEqual(publicKey, device.credentialPublicKey())
                || !"ACTIVE".equals(device.status())) {
            throw invalidInvitation();
        }
        writeAudit(invitation.usedByDeviceId(), null, "GATEWAY_ENROLLMENT", "ENROLLMENT_RECOVERED",
                device.paymentProvider(), device.receivingBankAccountId(), keyId,
                "{\"invitationIdentifier\":\"" + invitation.invitationIdentifier()
                        + "\",\"assignmentVersion\":" + device.assignmentVersion() + "}", now);
        return new PaymentGatewayEnrollmentResponse(device.deviceIdentifier(), device.credentialKeyId(),
                device.paymentProvider(), device.receivingBankAccountId(), device.assignmentVersion(),
                device.receivingSubscriptionId(), device.singleSimAuthorized(), device.status());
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
        User actor = requirePermission(principal, StaffPermission.GATEWAY_DEVICE_MANAGE);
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
        if (assignment.version() != request.expectedAssignmentVersion()) {
            throw new ConflictException("GATEWAY_ASSIGNMENT_VERSION_CONFLICT",
                    "The gateway assignment changed while this form was open. Refresh and review the current assignment.");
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
                select payment_provider_code, currency, active, player_deposits_enabled,
                       gateway_assignment_enabled
                from deposit_receiving_bank_accounts
                where id=?
                for update
                """, result -> result.next()
                ? new ReceivingAccount(result.getString("payment_provider_code"), result.getString("currency"),
                        result.getBoolean("active"), result.getBoolean("player_deposits_enabled"),
                        result.getBoolean("gateway_assignment_enabled"))
                : null, request.receivingBankAccountId());
        if (account == null) {
            throw new NotFoundException("DEPOSIT_BANK_ACCOUNT_NOT_FOUND", "Receiving account not found");
        }
        if (!PaymentGatewayProviderCatalog.supportsGatewayEnrollment(assignment.provider())
                || !account.active() || !account.playerDepositsEnabled() || !account.gatewayAssignmentEnabled()
                || !"ETB".equals(account.currency())
                || !assignment.provider().equals(account.providerCode())) {
            throw new ConflictException("GATEWAY_ACCOUNT_NOT_ELIGIBLE",
                    "The selected receiving account is not eligible for the device's payment provider");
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
                set receiving_bank_account_id=?, payment_provider=?, assignment_version=?,
                    receiving_subscription_id=?, single_sim_authorized=?, updated_at=?
                where id=? and assignment_version=?
                """, request.receivingBankAccountId(), assignment.provider(), nextVersion, request.receivingSubscriptionId(),
                request.singleSimAuthorized(), Timestamp.from(now), assignment.id(), assignment.version());
        if (deviceUpdated != 1) {
            throw new ConflictException("GATEWAY_ASSIGNMENT_CONCURRENT_CHANGE",
                    "The gateway assignment changed before this update could be applied");
        }
        jdbc.update("""
                insert into payment_gateway_device_assignments
                    (device_id, assignment_version, payment_provider, receiving_bank_account_id,
                     receiving_subscription_id, single_sim_authorized, valid_from, changed_by_user_id, created_at)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, assignment.id(), nextVersion, assignment.provider(), request.receivingBankAccountId(),
                request.receivingSubscriptionId(), request.singleSimAuthorized(),
                Timestamp.from(now), actor.getId(), Timestamp.from(now));
        writeAudit(assignment.id(), actor.getId(), null, "ACCOUNT_ASSIGNMENT_CHANGED",
                assignment.provider(), request.receivingBankAccountId(), null,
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
        User actor = requirePermission(principal, "REVOKED".equals(requestedStatus)
                ? StaffPermission.GATEWAY_DEVICE_REVOKE : StaffPermission.GATEWAY_DEVICE_MANAGE);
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

    private User requirePermission(BingoUserPrincipal principal, StaffPermission permission) {
        User actor = principal == null ? null : principal.getUser();
        if (actor == null || !actor.isActive() || !actor.hasStaffPermission(permission)) {
            throw new org.springframework.security.access.AccessDeniedException(
                    "An active staff account with the required payment gateway permission is required");
        }
        staffAuthorization.requireCurrentPermission(principal, permission.name());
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

    private record ReceivingAccount(String providerCode, String currency, boolean active,
            boolean playerDepositsEnabled, boolean gatewayAssignmentEnabled) {
    }

    private record InvitationRequest(String requestFingerprint) {
    }

    private record ReplaceableInvitation(long id, String displayName, String paymentProvider,
            long receivingBankAccountId, Long receivingSubscriptionId, boolean singleSimAuthorized, Instant usedAt) {
    }

    private record Invitation(long id, String invitationIdentifier, String paymentProvider, String displayName,
            long receivingBankAccountId, Long receivingSubscriptionId, boolean singleSimAuthorized,
            Long createdByUserId, Instant expiresAt, Instant usedAt, Long usedByDeviceId) {
    }

    private record RecoveredDevice(String deviceIdentifier, String displayName, String paymentProvider,
            long receivingBankAccountId, int assignmentVersion, Long receivingSubscriptionId,
            boolean singleSimAuthorized, String status, String credentialKeyId, byte[] credentialPublicKey) {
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
