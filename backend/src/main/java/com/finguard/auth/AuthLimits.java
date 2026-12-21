package com.finguard.auth;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class AuthLimits {
    private final JdbcTemplate db;

    AuthLimits(JdbcTemplate db) {
        this.db = db;
    }

    public void check(String scope, String key, int limit, int seconds) {
        Integer attempts = db.queryForObject("""
            INSERT INTO auth_rate_limits AS r (bucket, attempts, expires_at)
            VALUES (?, 1, now() + make_interval(secs => ?))
            ON CONFLICT (bucket) DO UPDATE
               SET attempts = CASE WHEN r.expires_at <= now() THEN 1 ELSE LEAST(r.attempts, ?) + 1 END,
                   expires_at = CASE WHEN r.expires_at <= now() THEN EXCLUDED.expires_at ELSE r.expires_at END
            RETURNING attempts
            """, Integer.class, AuthTokens.hash(scope + ":" + key), seconds, limit);
        if (attempts != null && attempts > limit) {
            throw new RateLimited(seconds);
        }
    }

    @Scheduled(fixedDelay = 300_000)
    void deleteExpired() {
        db.update("DELETE FROM auth_rate_limits WHERE expires_at <= now()");
        db.update("DELETE FROM password_reset_tokens WHERE expires_at <= now()");
        db.update("DELETE FROM sessions WHERE expires_at <= now()");
    }

    public static final class RateLimited extends RuntimeException {
        public final int retryAfter;

        RateLimited(int retryAfter) {
            this.retryAfter = retryAfter;
        }
    }
}
