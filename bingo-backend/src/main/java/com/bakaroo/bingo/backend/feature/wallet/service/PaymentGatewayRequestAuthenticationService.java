package com.bakaroo.bingo.backend.feature.wallet.service;

import com.bakaroo.bingo.backend.feature.wallet.security.GatewayDevicePrincipal;
import com.bakaroo.bingo.backend.feature.wallet.security.GatewayRequestRejectedException;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.Signature;
import java.security.spec.X509EncodedKeySpec;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PaymentGatewayRequestAuthenticationService {
    private static final Duration CLOCK_SKEW = Duration.ofMinutes(5);
    private static final int REQUESTS_PER_MINUTE = 60;

    private final JdbcTemplate jdbc;

    public PaymentGatewayRequestAuthenticationService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional
    public GatewayDevicePrincipal authenticate(
            String deviceIdentifier,
            String keyId,
            String timestampHeader,
            String nonce,
            String signatureHeader,
            byte[] canonicalRequest) {
        long requestTimestamp;
        try {
            requestTimestamp = Long.parseLong(timestampHeader);
        } catch (RuntimeException invalidTimestamp) {
            throw rejected(HttpStatus.UNAUTHORIZED, "GATEWAY_AUTHENTICATION_FAILED");
        }
        Instant now = Instant.now();
        Instant signedAt = Instant.ofEpochMilli(requestTimestamp);
        if (Duration.between(signedAt, now).abs().compareTo(CLOCK_SKEW) > 0
                || nonce == null || !nonce.matches("[A-Za-z0-9_-]{22,64}")
                || keyId == null || !keyId.matches("[0-9a-f]{64}")) {
            throw rejected(HttpStatus.UNAUTHORIZED, "GATEWAY_AUTHENTICATION_FAILED");
        }

        GatewayRow device = jdbc.query("""
                select id, device_identifier, receiving_bank_account_id, payment_provider,
                       assignment_version, receiving_subscription_id, single_sim_authorized,
                       status, credential_key_id, credential_public_key, previous_credential_key_id,
                       previous_credential_public_key, previous_credential_expires_at
                from payment_gateway_devices
                where device_identifier=?
                for update
                """, result -> result.next()
                ? new GatewayRow(result.getLong("id"), result.getString("device_identifier"),
                        result.getLong("receiving_bank_account_id"), result.getString("payment_provider"),
                        result.getString("status"), result.getString("credential_key_id"),
                        result.getBytes("credential_public_key"), result.getString("previous_credential_key_id"),
                        result.getBytes("previous_credential_public_key"),
                        result.getTimestamp("previous_credential_expires_at") == null ? null
                                : result.getTimestamp("previous_credential_expires_at").toInstant(),
                        result.getInt("assignment_version"),
                        result.getObject("receiving_subscription_id", Long.class),
                        result.getBoolean("single_sim_authorized"))
                : null, deviceIdentifier);
        boolean currentCredential = device != null
                && MessageDigest.isEqual(bytes(device.keyId()), bytes(keyId));
        boolean recoverableRotation = device != null
                && device.previousKeyId() != null
                && now.isBefore(device.previousExpiresAt())
                && MessageDigest.isEqual(bytes(device.previousKeyId()), bytes(keyId));
        if (device == null || (!currentCredential && !recoverableRotation)
                || !verify(currentCredential ? device.publicKey() : device.previousPublicKey(),
                        signatureHeader, canonicalRequest)) {
            throw rejected(HttpStatus.UNAUTHORIZED, "GATEWAY_AUTHENTICATION_FAILED");
        }
        if ("REVOKED".equals(device.status())) {
            throw rejected(HttpStatus.UNAUTHORIZED, "GATEWAY_DEVICE_REVOKED");
        }
        if (!"ACTIVE".equals(device.status())) {
            throw rejected(HttpStatus.FORBIDDEN, "GATEWAY_DEVICE_SUSPENDED");
        }

        try {
            jdbc.update("""
                    insert into payment_gateway_request_nonces (device_id, request_nonce, received_at)
                    values (?, ?, ?)
                    """, device.id(), nonce, Timestamp.from(now));
        } catch (DuplicateKeyException replay) {
            throw rejected(HttpStatus.CONFLICT, "GATEWAY_REQUEST_REPLAYED");
        }

        long minute = now.getEpochSecond() / 60;
        jdbc.update("""
                insert into payment_gateway_rate_windows (device_id, window_minute, request_count)
                values (?, ?, 1)
                on duplicate key update request_count =
                    if(request_count < ?, request_count + 1, request_count)
                """, device.id(), minute, REQUESTS_PER_MINUTE);
        int requestCount = jdbc.queryForObject("""
                select request_count from payment_gateway_rate_windows
                where device_id=? and window_minute=?
                """, (result, row) -> result.getInt(1), device.id(), minute);
        if (requestCount > REQUESTS_PER_MINUTE) {
            throw rejected(HttpStatus.TOO_MANY_REQUESTS, "GATEWAY_RATE_LIMITED");
        }

        return new GatewayDevicePrincipal(device.id(), device.deviceIdentifier(),
                device.receivingBankAccountId(), device.paymentProvider(), device.keyId(), keyId,
                device.assignmentVersion(), device.receivingSubscriptionId(), device.singleSimAuthorized());
    }

    @Transactional
    public boolean allowEnrollmentAttempt(String sourceAddress) {
        String fingerprint = fingerprint(("gateway-enrollment-ip-v1:" + sourceAddress)
                .getBytes(StandardCharsets.UTF_8));
        long minute = Instant.now().getEpochSecond() / 60;
        jdbc.update("""
                insert into payment_gateway_enrollment_rate_windows
                    (client_fingerprint, window_minute, request_count)
                values (?, ?, 1)
                on duplicate key update request_count =
                    if(request_count < 10, request_count + 1, request_count)
                """, fingerprint, minute);
        int requestCount = jdbc.queryForObject("""
                select request_count from payment_gateway_enrollment_rate_windows
                where client_fingerprint=? and window_minute=?
                """, (result, row) -> result.getInt(1), fingerprint, minute);
        return requestCount <= 10;
    }

    private boolean verify(byte[] encodedKey, String encodedSignature, byte[] request) {
        if (encodedKey == null || encodedSignature == null || encodedSignature.length() > 256) {
            return false;
        }
        try {
            var publicKey = KeyFactory.getInstance("EC").generatePublic(new X509EncodedKeySpec(encodedKey));
            var signature = Signature.getInstance("SHA256withECDSA");
            signature.initVerify(publicKey);
            signature.update(request);
            return signature.verify(Base64.getUrlDecoder().decode(encodedSignature));
        } catch (Exception invalidSignature) {
            return false;
        }
    }

    private static byte[] bytes(String value) {
        return value == null ? new byte[0] : value.getBytes(StandardCharsets.US_ASCII);
    }

    private static GatewayRequestRejectedException rejected(HttpStatus status, String code) {
        return new GatewayRequestRejectedException(status, code);
    }

    public static String fingerprint(byte[] publicKey) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(publicKey));
        } catch (Exception unavailable) {
            throw new IllegalStateException("SHA-256 is unavailable", unavailable);
        }
    }

    public static byte[] canonicalRequest(String method, String path, String timestamp, String nonce,
            String keyId, byte[] body) {
        try {
            String bodyHash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(body));
            return (method + "\n" + path + "\n" + timestamp + "\n" + nonce + "\n" + keyId + "\n" + bodyHash)
                    .getBytes(StandardCharsets.UTF_8);
        } catch (Exception unavailable) {
            throw new IllegalStateException("SHA-256 is unavailable", unavailable);
        }
    }

    private record GatewayRow(Long id, String deviceIdentifier, Long receivingBankAccountId,
            String paymentProvider, String status, String keyId, byte[] publicKey,
            String previousKeyId, byte[] previousPublicKey, Instant previousExpiresAt,
            int assignmentVersion, Long receivingSubscriptionId, boolean singleSimAuthorized) {
    }
}
