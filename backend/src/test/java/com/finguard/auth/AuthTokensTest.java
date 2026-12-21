package com.finguard.auth;


import java.security.KeyPairGenerator;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.UUID;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.JwtException;

import static org.junit.jupiter.api.Assertions.*;

class AuthTokensTest {
    private static final Instant NOW = Instant.parse("2026-01-01T00:00:00Z");
    private static final Duration TTL = Duration.ofMinutes(5);
    private static String key;

    @BeforeAll
    static void keyPair() throws Exception {
        var generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        key = Base64.getEncoder().encodeToString(generator.generateKeyPair().getPrivate().getEncoded());
    }

    @Test
    void verifiesSignedSessionClaims() {
        var tokens = at(NOW);
        var owner = UUID.randomUUID();
        var session = UUID.randomUUID();
        var access = tokens.issue(owner, session);
        assertEquals(300, access.expiresIn());
        var principal = tokens.verify(access.accessToken());
        assertEquals(owner, principal.userId());
        assertEquals(session, principal.sessionId());
        assertEquals(NOW.plusSeconds(access.expiresIn()), principal.accessExpiresAt());
    }

    @Test
    void refusesAnExpiredAccessToken() {
        var access = at(NOW).issue(UUID.randomUUID(), UUID.randomUUID());
        var later = at(NOW.plusSeconds(301));
        assertThrows(JwtException.class, () -> later.verify(access.accessToken()));
    }

    @Test
    void refusesATamperedSignature() {
        var tokens = at(NOW);
        String value = tokens.issue(UUID.randomUUID(), UUID.randomUUID()).accessToken();
        int signature = value.lastIndexOf('.') + 1;
        String changed = value.substring(0, signature) + (value.charAt(signature) == 'a' ? 'b' : 'a')
            + value.substring(signature + 1);
        assertThrows(JwtException.class, () -> tokens.verify(changed));
    }

    @Test
    void validatesPasswordInUtf8Bytes() {
        assertDoesNotThrow(() -> IdentityService.validatePassword("a".repeat(72)));
        assertThrows(AuthFailure.class, () -> IdentityService.validatePassword("é".repeat(37)));
        assertThrows(AuthFailure.class, () -> IdentityService.validatePassword("short"));
    }

    private AuthTokens at(Instant instant) {
        return new AuthTokens(key, TTL, Clock.fixed(instant, ZoneOffset.UTC));
    }
}
