package com.bakaroo.bingo.backend.feature.wallet.service;

import com.bakaroo.bingo.backend.feature.auth.service.EthiopianPhoneNormalizer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
public class PaymentGatewayPayerPhoneFingerprintService {
    public record Fingerprint(String value, String keyId, Instant expiresAt) {
    }

    private final EthiopianPhoneNormalizer phoneNormalizer;
    private final String keyId;
    private final byte[] secret;
    private final int retentionDays;

    public PaymentGatewayPayerPhoneFingerprintService(
            EthiopianPhoneNormalizer phoneNormalizer,
            @Value("${app.payment-gateway.payer-phone-fingerprint.key-id:v1}") String keyId,
            @Value("${app.payment-gateway.payer-phone-fingerprint.secret:}") String secret,
            @Value("${app.payment-gateway.payer-phone-fingerprint.retention-days:30}") int retentionDays) {
        this.phoneNormalizer = phoneNormalizer;
        this.keyId = keyId;
        this.retentionDays = retentionDays;
        if (!keyId.matches("[A-Za-z0-9._-]{1,40}")) {
            throw new IllegalStateException("Payment gateway payer-phone fingerprint key ID is invalid");
        }
        if (secret.isBlank()) {
            this.secret = null;
        } else {
            byte[] keyBytes = secret.getBytes(StandardCharsets.UTF_8);
            if (keyBytes.length < 32) {
                throw new IllegalStateException(
                        "Payment gateway payer-phone fingerprint secret must be at least 32 bytes");
            }
            this.secret = keyBytes;
        }
        if (retentionDays < 1 || retentionDays > 3650) {
            throw new IllegalStateException("Payment gateway payer-phone fingerprint retention is invalid");
        }
    }

    public boolean isConfigured() {
        return secret != null;
    }

    public Fingerprint create(String rawPhoneNumber, Instant now) {
        if (rawPhoneNumber == null || rawPhoneNumber.isBlank() || secret == null) {
            return null;
        }
        String normalized = phoneNormalizer.normalize(rawPhoneNumber);
        return new Fingerprint(hmac(normalized), keyId, now.plus(retentionDays, ChronoUnit.DAYS));
    }

    public Fingerprint createNormalized(String normalizedPhoneNumber, Instant now) {
        if (normalizedPhoneNumber == null || normalizedPhoneNumber.isBlank() || secret == null) {
            return null;
        }
        String normalized = phoneNormalizer.normalize(normalizedPhoneNumber);
        return new Fingerprint(hmac(normalized), keyId, now.plus(retentionDays, ChronoUnit.DAYS));
    }

    public boolean matches(String leftValue, String leftKeyId, Instant leftExpiresAt,
            String rightValue, String rightKeyId, Instant rightExpiresAt, Instant now) {
        return secret != null
                && leftValue != null && rightValue != null
                && keyId.equals(leftKeyId) && keyId.equals(rightKeyId)
                && leftExpiresAt != null && leftExpiresAt.isAfter(now)
                && rightExpiresAt != null && rightExpiresAt.isAfter(now)
                && MessageDigest.isEqual(leftValue.getBytes(StandardCharsets.US_ASCII),
                        rightValue.getBytes(StandardCharsets.US_ASCII));
    }

    private String hmac(String normalizedPhoneNumber) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret, "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(normalizedPhoneNumber.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException exception) {
            throw new IllegalStateException("Unable to fingerprint gateway payer phone", exception);
        }
    }
}
