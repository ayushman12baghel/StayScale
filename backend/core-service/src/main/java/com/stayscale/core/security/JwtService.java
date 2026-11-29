package com.stayscale.core.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Stateless HMAC-SHA256 JWT issuer and verifier built on standard Java {@link Mac} cryptography
 * so Spring Boot 4 / Jackson 3 serialization works with zero third-party JWT dependency conflicts.
 */
@Service
public class JwtService {

    private static final Base64.Encoder URL_ENCODER = Base64.getUrlEncoder().withoutPadding();
    private static final Base64.Decoder URL_DECODER = Base64.getUrlDecoder();
    private static final String HEADER_B64 = URL_ENCODER.encodeToString(
            "{\"alg\":\"HS256\",\"typ\":\"JWT\"}".getBytes(StandardCharsets.UTF_8));

    private final byte[] secretBytes;
    private final long tokenTtlSeconds;
    private final ObjectMapper objectMapper;

    public JwtService(
            @Value("${stayscale.auth.jwt-secret:stayscale-dev-jwt-secret-change-in-prod-32bytes-minimum!}") String secret,
            @Value("${stayscale.auth.token-ttl-seconds:86400}") long tokenTtlSeconds,
            ObjectMapper objectMapper
    ) {
        this.secretBytes = secret.getBytes(StandardCharsets.UTF_8);
        this.tokenTtlSeconds = tokenTtlSeconds;
        this.objectMapper = objectMapper;
    }

    public String generateToken(AuthenticatedUser user) {
        Instant now = Instant.now();
        Instant expiresAt = now.plusSeconds(tokenTtlSeconds);

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("sub", user.id());
        payload.put("email", user.email());
        payload.put("name", user.fullName());
        payload.put("role", user.role());
        payload.put("iat", now.getEpochSecond());
        payload.put("exp", expiresAt.getEpochSecond());

        byte[] payloadBytes = objectMapper.writeValueAsBytes(payload);
        String payloadB64 = URL_ENCODER.encodeToString(payloadBytes);
        String signingInput = HEADER_B64 + "." + payloadB64;
        String signatureB64 = URL_ENCODER.encodeToString(sign(signingInput));
        return signingInput + "." + signatureB64;
    }

    public Optional<AuthenticatedUser> parseToken(String token) {
        if (token == null || token.isBlank()) {
            return Optional.empty();
        }
        String[] parts = token.split("\\.");
        if (parts.length != 3) {
            return Optional.empty();
        }
        try {
            String headerJson = new String(URL_DECODER.decode(parts[0]), StandardCharsets.UTF_8);
            Map<String, Object> header = objectMapper.readValue(headerJson, new TypeReference<>() {});
            if (!"HS256".equals(header.get("alg"))) {
                return Optional.empty();
            }

            String signingInput = parts[0] + "." + parts[1];
            byte[] expectedSig = sign(signingInput);
            byte[] providedSig = URL_DECODER.decode(parts[2]);
            // Constant-time comparison prevents timing side-channel signature forgery.
            if (!MessageDigest.isEqual(expectedSig, providedSig)) {
                return Optional.empty();
            }

            byte[] payloadBytes = URL_DECODER.decode(parts[1]);
            Map<String, Object> claims = objectMapper.readValue(
                    new String(payloadBytes, StandardCharsets.UTF_8),
                    new TypeReference<>() {}
            );

            Object expRaw = claims.get("exp");
            if (!(expRaw instanceof Number expNum) || expNum.longValue() <= Instant.now().getEpochSecond()) {
                return Optional.empty();
            }

            String id = stringClaim(claims.get("sub"));
            String email = stringClaim(claims.get("email"));
            String fullName = stringClaim(claims.get("name"));
            String role = stringClaim(claims.get("role"));
            if (id == null || email == null || fullName == null) {
                return Optional.empty();
            }
            return Optional.of(new AuthenticatedUser(id, email, fullName, role != null ? role : "TRAVELER"));
        } catch (Exception ex) {
            return Optional.empty();
        }
    }

    public long getTokenTtlSeconds() {
        return tokenTtlSeconds;
    }

    private byte[] sign(String input) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secretBytes, "HmacSHA256"));
            return mac.doFinal(input.getBytes(StandardCharsets.UTF_8));
        } catch (Exception ex) {
            throw new IllegalStateException("Unable to compute HMAC-SHA256 JWT signature", ex);
        }
    }

    private String stringClaim(Object value) {
        if (value == null) return null;
        String text = value.toString();
        return text.isBlank() ? null : text;
    }
}
