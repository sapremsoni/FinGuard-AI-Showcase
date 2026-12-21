package com.finguard.auth;

import org.springframework.http.HttpStatus;

final class AuthFailure extends RuntimeException {
    final HttpStatus status;
    final String code;

    AuthFailure(HttpStatus status, String code, String detail) {
        super(detail);
        this.status = status;
        this.code = code;
    }

    static AuthFailure invalidCredentials() {
        return new AuthFailure(HttpStatus.UNAUTHORIZED, "AUTH_REQUIRED", "Invalid or expired credentials.");
    }

    static AuthFailure invalidReset() {
        return new AuthFailure(HttpStatus.BAD_REQUEST, "INVALID_RESET_TOKEN", "The reset link is invalid or expired.");
    }

    static AuthFailure invalidPassword() {
        return new AuthFailure(HttpStatus.BAD_REQUEST, "INVALID_PASSWORD",
            "Use at least 12 characters and at most 72 UTF-8 bytes.");
    }
}
