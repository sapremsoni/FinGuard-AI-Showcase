package com.finguard.security;

import java.time.Instant;
import java.util.UUID;

public record SessionPrincipal(UUID userId, UUID sessionId, Instant accessExpiresAt) {
    public SessionPrincipal(UUID userId, UUID sessionId) {
        this(userId, sessionId, null);
    }
}
