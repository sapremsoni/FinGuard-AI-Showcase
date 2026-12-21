package com.finguard.auth;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;

@Component
class AuthHttp {
    static final String REFRESH = "fg_refresh";
    static final String CSRF = "fg_csrf";
    private final String origin;
    private final boolean secure;
    private final Clock clock;

    AuthHttp(@Value("${finguard.auth.public-origin}") String origin, Clock clock) {
        URI url = URI.create(origin);
        if (url.getHost() == null || !origin.equals(url.getScheme() + "://" + url.getRawAuthority()) ||
            url.getRawUserInfo() != null) {
            throw new IllegalArgumentException("APP_PUBLIC_ORIGIN must be an HTTP(S) origin without a path");
        }
        secure = "https".equals(url.getScheme());
        if (!secure && (!"http".equals(url.getScheme()) ||
            !java.util.Set.of("127.0.0.1", "localhost", "[::1]").contains(url.getHost()))) {
            throw new IllegalArgumentException("APP_PUBLIC_ORIGIN must use HTTPS outside loopback");
        }
        this.origin = origin;
        this.clock = clock;
    }

    void requireOrigin(HttpServletRequest request) {
        if (!origin.equals(request.getHeader(HttpHeaders.ORIGIN))) {
            throw new AuthFailure(HttpStatus.FORBIDDEN, "FORBIDDEN", "The request origin is not allowed.");
        }
    }

    void requireCsrf(HttpServletRequest request) {
        requireOrigin(request);
        String expected = cookie(request, CSRF);
        String supplied = request.getHeader("X-CSRF-Token");
        if (!validToken(expected) || !validToken(supplied) || !MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.US_ASCII), supplied.getBytes(StandardCharsets.US_ASCII))) {
            throw new AuthFailure(HttpStatus.FORBIDDEN, "FORBIDDEN", "Session verification failed.");
        }
    }

    String refreshCookie(HttpServletRequest request) {
        return cookie(request, REFRESH);
    }

    void setCookies(HttpHeaders headers, IdentityService.SessionGrant grant, String csrf) {
        Duration lifetime = Duration.between(clock.instant(), grant.expiresAt());
        cookieHeaders(headers, grant.refreshToken(), csrf, lifetime.isNegative() ? Duration.ZERO : lifetime);
    }

    void clearCookies(HttpHeaders headers) {
        cookieHeaders(headers, "", "", Duration.ZERO);
    }

    private void cookieHeaders(HttpHeaders headers, String refresh, String csrf, Duration lifetime) {
        headers.add(HttpHeaders.SET_COOKIE, ResponseCookie.from(REFRESH, refresh)
            .httpOnly(true).secure(secure).path("/api/v1/auth").sameSite("Strict").maxAge(lifetime).build().toString());
        headers.add(HttpHeaders.SET_COOKIE, ResponseCookie.from(CSRF, csrf)
            .secure(secure).path("/").sameSite("Strict").maxAge(lifetime).build().toString());
    }

    static String clientAddress(HttpServletRequest request) {
        String address = request.getHeader("X-FinGuard-Client-IP");
        return address != null && address.matches("[0-9A-Fa-f:.]{1,64}") ? address : request.getRemoteAddr();
    }

    static boolean validToken(String value) {
        return value != null && value.matches("[A-Za-z0-9_-]{43}");
    }

    private static String cookie(HttpServletRequest request, String name) {
        if (request.getCookies() == null) return null;
        var matches = Arrays.stream(request.getCookies()).filter(c -> name.equals(c.getName())).toList();
        return matches.size() == 1 ? matches.getFirst().getValue() : null;
    }
}
