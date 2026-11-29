package com.stayscale.core.security;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class JwtServiceTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void generatesAndParsesValidToken() {
        JwtService jwtService = new JwtService("test-secret-key-with-plenty-of-entropy-1234", 3600L, objectMapper);
        AuthenticatedUser original = new AuthenticatedUser("usr_abc", "ayush@stayscale.dev", "Ayush Baghel", "TRAVELER");

        String token = jwtService.generateToken(original);
        Optional<AuthenticatedUser> parsed = jwtService.parseToken(token);

        assertTrue(parsed.isPresent());
        assertEquals(original, parsed.get());
    }

    @Test
    void rejectsTamperedOrExpiredToken() {
        JwtService validService = new JwtService("secret-one-with-at-least-32-characters!", 3600L, objectMapper);
        JwtService expiredService = new JwtService("secret-one-with-at-least-32-characters!", -10L, objectMapper);
        AuthenticatedUser user = new AuthenticatedUser("usr_1", "u@test.com", "Test User", "TRAVELER");

        String token = validService.generateToken(user);
        String tampered = token.substring(0, token.length() - 4) + "AAAA";
        assertTrue(validService.parseToken(tampered).isEmpty(), "Tampered JWT must be rejected");
        assertTrue(validService.parseToken("not.a.jwt").isEmpty(), "Malformed JWT must be rejected");

        String expired = expiredService.generateToken(user);
        assertTrue(validService.parseToken(expired).isEmpty(), "Expired JWT must be rejected");
    }
}
