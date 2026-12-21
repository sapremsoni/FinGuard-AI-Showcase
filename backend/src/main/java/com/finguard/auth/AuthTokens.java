package com.finguard.auth;

import com.finguard.security.SessionPrincipal;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.security.interfaces.RSAPrivateCrtKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.RSAPublicKeySpec;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import com.nimbusds.jose.jwk.JWKSet;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.stereotype.Component;

@Component
class AuthTokens {
    private static final String ISSUER = "finguard";
    private static final String AUDIENCE = "finguard-api";
    private static final SecureRandom RANDOM = new SecureRandom();

    private final Clock clock;
    private final Duration ttl;
    private final JwtEncoder encoder;
    private final JwtDecoder decoder;
    private final String keyId;

    AuthTokens(@Value("${finguard.auth.private-key}") String pkcs8,
               @Value("${finguard.auth.access-ttl}") Duration ttl, Clock clock) {
        this.clock = clock;
        if (ttl.isNegative() || ttl.isZero() || ttl.compareTo(Duration.ofMinutes(15)) > 0) {
            throw new IllegalArgumentException("AUTH_ACCESS_TTL must be positive and at most 15 minutes");
        }
        this.ttl = ttl;
        try {
            var factory = KeyFactory.getInstance("RSA");
            var privateKey = (RSAPrivateCrtKey) factory.generatePrivate(
                new PKCS8EncodedKeySpec(Base64.getDecoder().decode(pkcs8)));
            if (privateKey.getModulus().bitLength() < 2048) {
                throw new IllegalArgumentException("AUTH_SIGNING_KEY must be at least 2048 bits");
            }
            var publicKey = (RSAPublicKey) factory.generatePublic(
                new RSAPublicKeySpec(privateKey.getModulus(), privateKey.getPublicExponent()));
            keyId = hash(Base64.getEncoder().encodeToString(publicKey.getEncoded())).substring(0, 24);
            var jwk = new RSAKey.Builder(publicKey).privateKey(privateKey).keyID(keyId).build();
            encoder = new NimbusJwtEncoder(new ImmutableJWKSet<>(new JWKSet(jwk)));
            var verifier = NimbusJwtDecoder.withPublicKey(publicKey).build();
            var timestamp = new JwtTimestampValidator(Duration.ZERO);
            timestamp.setClock(clock);
            verifier.setJwtValidator(new DelegatingOAuth2TokenValidator<>(timestamp,
                new JwtIssuerValidator(ISSUER), new JwtClaimValidator<List<String>>("aud",
                    audiences -> audiences != null && audiences.contains(AUDIENCE))));
            decoder = verifier;
        } catch (GeneralSecurityException | IllegalArgumentException | ClassCastException invalidKey) {
            throw new IllegalArgumentException("AUTH_SIGNING_KEY must be a Base64 RSA PKCS#8 private key");
        }
    }

    Access issue(UUID userId, UUID sessionId) {
        Instant now = clock.instant();
        var claims = JwtClaimsSet.builder()
            .issuer(ISSUER).subject(userId.toString()).audience(List.of(AUDIENCE))
            .issuedAt(now).expiresAt(now.plus(ttl)).claim("sid", sessionId.toString()).build();
        var header = JwsHeader.with(org.springframework.security.oauth2.jose.jws.SignatureAlgorithm.RS256)
            .keyId(keyId).build();
        return new Access(encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue(), ttl.toSeconds());
    }

    SessionPrincipal verify(String token) {
        Jwt jwt = decoder.decode(token);
        if (jwt.getExpiresAt() == null || jwt.getSubject() == null || jwt.getClaimAsString("sid") == null) {
            throw new BadJwtException("Missing access claims");
        }
        return new SessionPrincipal(UUID.fromString(jwt.getSubject()), UUID.fromString(jwt.getClaimAsString("sid")), jwt.getExpiresAt());
    }

    static String randomToken() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    static String hash(String value) {
        try {
            return HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException unavailable) {
            throw new IllegalStateException("SHA-256 is unavailable", unavailable);
        }
    }

    record Access(String accessToken, long expiresIn) {}
}
