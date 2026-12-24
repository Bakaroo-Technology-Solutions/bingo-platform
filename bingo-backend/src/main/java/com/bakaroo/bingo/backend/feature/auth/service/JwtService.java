package com.bakaroo.bingo.backend.feature.auth.service;

import com.bakaroo.bingo.backend.config.JwtProperties;
import com.bakaroo.bingo.backend.feature.user.entity.User;
import com.bakaroo.bingo.backend.feature.playerapp.service.PlayerSessionDurationService;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Autowired;

@Service
public class JwtService {

    private static final long DEFAULT_PLAYER_SESSION_TTL_SECONDS = 72L * 60 * 60;
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Base64.Encoder URL_ENCODER = Base64.getUrlEncoder().withoutPadding();
    private static final Base64.Decoder URL_DECODER = Base64.getUrlDecoder();

    private final JwtProperties jwtProperties;
    private final PlayerSessionDurationService playerSessionDurationService;
    private final SecretKeySpec secretKey;

    @Autowired
    public JwtService(JwtProperties jwtProperties, PlayerSessionDurationService playerSessionDurationService) {
        this.jwtProperties = jwtProperties;
        this.playerSessionDurationService = playerSessionDurationService;
        byte[] secretBytes = jwtProperties.secret().getBytes(StandardCharsets.UTF_8);
        if (secretBytes.length < 32) {
            throw new IllegalArgumentException("JWT signing secret must contain at least 32 UTF-8 bytes");
        }
        this.secretKey = new SecretKeySpec(secretBytes, "HmacSHA256");
    }

    public JwtService(JwtProperties jwtProperties) {
        this.jwtProperties = jwtProperties;
        this.playerSessionDurationService = null;
        byte[] secretBytes = jwtProperties.secret().getBytes(StandardCharsets.UTF_8);
        if (secretBytes.length < 32) {
            throw new IllegalArgumentException("JWT signing secret must contain at least 32 UTF-8 bytes");
        }
        this.secretKey = new SecretKeySpec(secretBytes, "HmacSHA256");
    }

    public String generateToken(User user) {
        return generateToken(user, null);
    }

    public String generateToken(User user, String playerSessionId) {
        long ttlSeconds = playerSessionId == null
                ? jwtProperties.accessTokenTtlSeconds()
                : getPlayerExpirationSeconds();
        return generateToken(user, playerSessionId, ttlSeconds);
    }

    public String generateToken(User user, String playerSessionId, long ttlSeconds) {
        long issuedAt = Instant.now().getEpochSecond();
        Map<String, Object> claims = new HashMap<>();
        claims.put("sub", user.getNormalizedPhone() != null ? user.getNormalizedPhone() : user.getEmail());
        claims.put("iat", issuedAt);
        claims.put("exp", Math.addExact(issuedAt, ttlSeconds));
        claims.put("uid", user.getId());
        claims.put("tokenVersion", user.getSecurityTokenVersion());
        claims.put("roles", user.getRoles().stream().map(Enum::name).toList());
        if (playerSessionId != null) claims.put("sid", playerSessionId);
        try {
            String header = URL_ENCODER.encodeToString(JSON.writeValueAsBytes(Map.of("alg", "HS256", "typ", "JWT")));
            String payload = URL_ENCODER.encodeToString(JSON.writeValueAsBytes(claims));
            String signingInput = header + "." + payload;
            return signingInput + "." + URL_ENCODER.encodeToString(sign(signingInput));
        } catch (java.io.IOException error) {
            throw new IllegalStateException("Unable to encode JWT claims", error);
        }
    }

    public String extractPlayerSessionId(String token) {
        Object value = parseClaims(token).get("sid");
        return value instanceof String sessionId ? sessionId : null;
    }

    public long extractTokenVersion(String token) {
        Object value = parseClaims(token).get("tokenVersion");
        if (!(value instanceof Number version)) {
            throw new IllegalArgumentException("Token version claim is missing");
        }
        return version.longValue();
    }

    public Instant extractExpiration(String token) {
        return Instant.ofEpochSecond(numberClaim(parseClaims(token), "exp"));
    }

    public String newPlayerSessionId() { return UUID.randomUUID().toString(); }

    public Instant tokenExpiresAt() {
        return tokenExpiresAt(getPlayerExpirationSeconds());
    }

    public Instant tokenExpiresAt(long ttlSeconds) {
        return Instant.now().plusSeconds(ttlSeconds);
    }

    public String extractSubject(String token) {
        Object subject = parseClaims(token).get("sub");
        return subject instanceof String value ? value : null;
    }

    public Long extractUserId(String token) {
        Object userId = parseClaims(token).get("uid");
        return userId instanceof Number number ? number.longValue() : null;
    }

    public boolean isTokenValid(String token, String subject) {
        Map<String, Object> claims = parseClaims(token);
        return subject.equals(claims.get("sub"));
    }

    public boolean isTokenValidForUser(String token, Long userId, long currentTokenVersion) {
        Map<String, Object> claims = parseClaims(token);
        Object tokenUserId = claims.get("uid");
        Object tokenVersion = claims.get("tokenVersion");
        return userId != null && tokenUserId instanceof Number number && userId.longValue() == number.longValue()
                && tokenVersion instanceof Number version && currentTokenVersion == version.longValue()
                && claims.containsKey("exp");
    }

    public long getExpirationSeconds() {
        return jwtProperties.accessTokenTtlSeconds();
    }

    public long getPlayerExpirationSeconds() {
        return playerSessionDurationService == null
                ? DEFAULT_PLAYER_SESSION_TTL_SECONDS
                : playerSessionDurationService.getDurationSeconds();
    }

    private Map<String, Object> parseClaims(String token) {
        try {
            String[] parts = token.split("\\.", -1);
            if (parts.length != 3) throw new JwtTokenException("Malformed JWT");
            Map<String, Object> header = JSON.readValue(URL_DECODER.decode(parts[0]), new TypeReference<>() {});
            if (!"HS256".equals(header.get("alg"))) throw new JwtTokenException("Unsupported JWT algorithm");
            byte[] suppliedSignature = URL_DECODER.decode(parts[2]);
            if (!MessageDigest.isEqual(sign(parts[0] + "." + parts[1]), suppliedSignature)) {
                throw new JwtTokenException("Invalid JWT signature");
            }
            Map<String, Object> claims = JSON.readValue(URL_DECODER.decode(parts[1]), new TypeReference<>() {});
            Object notBefore = claims.get("nbf");
            if (notBefore != null && (!(notBefore instanceof Number number)
                    || number.longValue() > Instant.now().getEpochSecond())) {
                throw new JwtTokenException("JWT is not yet valid");
            }
            long expiration = numberClaim(claims, "exp");
            if (expiration <= Instant.now().getEpochSecond()) throw new JwtTokenException("JWT has expired");
            return claims;
        } catch (JwtTokenException error) {
            throw error;
        } catch (RuntimeException | java.io.IOException error) {
            throw new JwtTokenException("Invalid JWT", error);
        }
    }

    private byte[] sign(String value) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(secretKey);
            return mac.doFinal(value.getBytes(StandardCharsets.US_ASCII));
        } catch (GeneralSecurityException error) {
            throw new IllegalStateException("HMAC-SHA256 is unavailable", error);
        }
    }

    private static long numberClaim(Map<String, Object> claims, String name) {
        Object value = claims.get(name);
        if (value instanceof Number number) return number.longValue();
        throw new JwtTokenException("JWT claim is missing or invalid: " + name);
    }
}
