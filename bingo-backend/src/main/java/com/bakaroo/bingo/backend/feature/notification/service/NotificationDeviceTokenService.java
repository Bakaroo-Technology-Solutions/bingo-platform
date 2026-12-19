package com.bakaroo.bingo.backend.feature.notification.service;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Base64;
import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Stores only a keyed token fingerprint and authenticated ciphertext. */
@Service
public class NotificationDeviceTokenService {
    private final JdbcTemplate jdbc;
    private final byte[] encryptionKey;
    private final byte[] fingerprintKey;
    private final SecureRandom random = new SecureRandom();

    public NotificationDeviceTokenService(JdbcTemplate jdbc,
            @Value("${app.notifications.fcm.token-encryption-key:}") String encryptionKey,
            @Value("${app.notifications.fcm.token-fingerprint-key:}") String fingerprintKey) {
        this.jdbc = jdbc;
        this.encryptionKey = decode(encryptionKey);
        this.fingerprintKey = decode(fingerprintKey);
    }

    public boolean isConfigured() { return encryptionKey.length == 32 && fingerprintKey.length >= 32; }

    @Transactional
    public void register(long userId, String sessionId, String platform, String token) {
        if (!isConfigured()) throw new IllegalStateException("PUSH_REGISTRATION_UNAVAILABLE");
        String normalized = token == null ? "" : token.trim();
        if (normalized.length() < 20 || normalized.length() > 4096) throw new IllegalArgumentException("INVALID_DEVICE_TOKEN");
        String hash = fingerprint(normalized);
        String ciphertext = encrypt(normalized);
        jdbc.update("update notification_device_tokens set active=false,updated_at=current_timestamp(6) where user_id=? and session_id=? and active=true and token_hash<>?", userId, sessionId, hash);
        jdbc.update("""
                insert into notification_device_tokens(user_id,session_id,platform,token_hash,token_ciphertext,active,last_seen_at,created_at,updated_at)
                values(?,?,?,?,?,true,current_timestamp(6),current_timestamp(6),current_timestamp(6))
                on duplicate key update user_id=values(user_id),session_id=values(session_id),platform=values(platform),token_hash=values(token_hash),
                  token_ciphertext=values(token_ciphertext),active=true,last_seen_at=current_timestamp(6),updated_at=current_timestamp(6)
                """, userId, sessionId, platform, hash, ciphertext);
    }

    @Transactional
    public void disassociateSession(long userId, String sessionId) {
        if (sessionId != null) jdbc.update("update notification_device_tokens set active=false,updated_at=current_timestamp(6) where user_id=? and session_id=?", userId, sessionId);
    }

    @Transactional
    public void disassociateCurrentToken(long userId, String sessionId, String token) {
        if (token != null && !token.isBlank()) jdbc.update("update notification_device_tokens set active=false,updated_at=current_timestamp(6) where user_id=? and session_id=? and token_hash=?", userId, sessionId, fingerprint(token.trim()));
    }

    @Transactional
    public void removeInvalidToken(long tokenId) {
        jdbc.update("update notification_device_tokens set active=false,updated_at=current_timestamp(6) where id=?", tokenId);
    }

    public record DeviceToken(long id, String token) { }

    public java.util.List<DeviceToken> activeTokens(long userId) {
        if (!isConfigured()) return java.util.List.of();
        return jdbc.query("""
                select t.id,t.token_ciphertext from notification_device_tokens t join users u on u.id=t.user_id
                where t.user_id=? and t.active=true and t.platform='ANDROID' and u.status='ACTIVE'
                  and u.active_player_session_id=t.session_id and u.active_player_session_expires_at>current_timestamp(6)
                order by t.last_seen_at desc limit 10
                """,
                (rs, row) -> new DeviceToken(rs.getLong(1), decrypt(rs.getString(2))), userId);
    }

    /** Revalidates a previously loaded token immediately before handing it to FCM. */
    public boolean isActive(long userId, long tokenId) {
        return !jdbc.query("""
                select id from notification_device_tokens t join users u on u.id=t.user_id
                where t.id=? and t.user_id=? and t.active=true and t.platform='ANDROID'
                  and u.status='ACTIVE' and u.active_player_session_id=t.session_id
                  and u.active_player_session_expires_at>current_timestamp(6)
                """, (rs, row) -> rs.getLong(1), tokenId, userId).isEmpty();
    }

    private String fingerprint(String value) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(fingerprintKey, "HmacSHA256"));
            return java.util.HexFormat.of().formatHex(mac.doFinal(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) { throw new IllegalStateException("TOKEN_FINGERPRINT_FAILED", e); }
    }

    private String encrypt(String value) {
        try {
            byte[] iv = new byte[12]; random.nextBytes(iv);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(encryptionKey, "AES"), new GCMParameterSpec(128, iv));
            byte[] encrypted = cipher.doFinal(value.getBytes(StandardCharsets.UTF_8));
            byte[] result = new byte[iv.length + encrypted.length]; System.arraycopy(iv,0,result,0,iv.length); System.arraycopy(encrypted,0,result,iv.length,encrypted.length);
            return Base64.getEncoder().encodeToString(result);
        } catch (Exception e) { throw new IllegalStateException("TOKEN_ENCRYPTION_FAILED", e); }
    }

    private String decrypt(String encoded) {
        try {
            byte[] value = Base64.getDecoder().decode(encoded); byte[] iv = java.util.Arrays.copyOfRange(value,0,12);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(encryptionKey,"AES"),new GCMParameterSpec(128,iv));
            return new String(cipher.doFinal(java.util.Arrays.copyOfRange(value,12,value.length)),StandardCharsets.UTF_8);
        } catch (Exception e) { throw new IllegalStateException("TOKEN_DECRYPTION_FAILED", e); }
    }

    private static byte[] decode(String encoded) {
        if (encoded == null || encoded.isBlank()) return new byte[0];
        try { return Base64.getDecoder().decode(encoded); } catch (IllegalArgumentException e) { return new byte[0]; }
    }
}
