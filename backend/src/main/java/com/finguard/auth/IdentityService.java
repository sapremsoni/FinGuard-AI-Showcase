package com.finguard.auth;

import com.finguard.security.SessionPrincipal;
import com.finguard.document.DocumentExport;
import com.finguard.planning.PlanningExport;
import com.finguard.simulator.VirtualBank;
import com.finguard.finance.LedgerAccounts;
import com.finguard.finance.LedgerTransactions;

import java.nio.charset.StandardCharsets;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import static com.finguard.auth.AuthTokens.hash;

@Service
public class IdentityService {
    private static final int SESSION_DAYS = 30;
    private final JdbcTemplate db;
    private final PasswordEncoder passwords;
    private final Clock clock;
    private final LedgerAccounts accounts;
    private final LedgerTransactions transactions;
    private final DocumentExport documents;
    private final PlanningExport planning;
    private final VirtualBank virtualBank;
    private final String dummyHash;

    IdentityService(JdbcTemplate db, PasswordEncoder passwords, Clock clock,
                    LedgerAccounts accounts, LedgerTransactions transactions, DocumentExport documents, PlanningExport planning, VirtualBank virtualBank) {
        this.db = db;
        this.passwords = passwords;
        this.clock = clock;
        this.accounts = accounts;
        this.transactions = transactions;
        this.documents = documents;
        this.planning = planning;
        this.virtualBank = virtualBank;
        dummyHash = passwords.encode(AuthTokens.randomToken());
    }

    static String normalizeEmail(String value) {
        return value.strip().toLowerCase(Locale.ROOT);
    }

    static void validatePassword(String value) {
        if (value.codePointCount(0, value.length()) < 12 ||
            value.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw AuthFailure.invalidPassword();
        }
    }

    @Transactional
    Profile register(String email, String displayName, String password) {
        validatePassword(password);
        UUID userId = UUID.randomUUID();
        int inserted = db.update("""
            INSERT INTO users (id, email, display_name, password_hash) VALUES (?, ?, ?, ?)
            ON CONFLICT (email) DO NOTHING
            """, userId, normalizeEmail(email), displayName.strip(), passwords.encode(password));
        if (inserted == 0) {
            throw new AuthFailure(HttpStatus.CONFLICT, "EMAIL_IN_USE", "An account already uses this email.");
        }
        db.update("INSERT INTO user_roles (user_id, role) VALUES (?, 'USER')", userId);
        accounts.seedCategories(userId);
        return profile(userId);
    }

    @Transactional
    SessionGrant login(String email, String password) {
        var account = db.query("""
            SELECT id, password_hash, suspended FROM users WHERE email = ? FOR UPDATE
            """, (rs, row) -> new Credential(rs.getObject("id", UUID.class), rs.getString("password_hash"), rs.getBoolean("suspended")),
            normalizeEmail(email)).stream().findFirst();
        String passwordHash = account.map(Credential::hash).orElse(dummyHash);
        if (password.getBytes(StandardCharsets.UTF_8).length > 72 ||
            !passwords.matches(password, passwordHash) || account.isEmpty() || account.get().suspended()) {
            throw AuthFailure.invalidCredentials();
        }
        UUID userId = account.get().id();
        UUID sessionId = UUID.randomUUID();
        Instant deadline = clock.instant().plus(SESSION_DAYS, ChronoUnit.DAYS);
        db.update("INSERT INTO sessions (id, user_id, expires_at) VALUES (?, ?, ?)",
            sessionId, userId, utc(deadline));
        return createRefresh(new SessionPrincipal(userId, sessionId), deadline);
    }

    @Transactional
    Optional<SessionGrant> refresh(String value) {
        String digest = hash(value);
        var owner = lockRefreshOwner(digest);
        if (owner.isEmpty()) return Optional.empty();
        var row = db.query("""
            SELECT s.id, s.expires_at, s.revoked_at IS NOT NULL AS revoked,
                   r.consumed_at IS NOT NULL AS consumed
              FROM sessions s JOIN refresh_tokens r ON r.session_id = s.id
             WHERE r.token_hash = ?
            """, (rs, index) -> new RefreshRow(rs.getObject("id", UUID.class), instant(rs, "expires_at"),
                rs.getBoolean("revoked"), rs.getBoolean("consumed")), digest).stream().findFirst();
        if (row.isEmpty()) return Optional.empty();
        RefreshRow previous = row.get();
        if (previous.revoked() || !previous.expiresAt().isAfter(clock.instant())) return Optional.empty();
        if (previous.consumed()) {
            revoke(owner.get(), previous.sessionId());
            // Returning rather than throwing commits the replay revocation.
            return Optional.empty();
        }
        db.update("UPDATE refresh_tokens SET consumed_at = now() WHERE token_hash = ?", digest);
        db.update("UPDATE sessions SET refreshed_at = now() WHERE id = ?", previous.sessionId());
        return Optional.of(createRefresh(new SessionPrincipal(owner.get(), previous.sessionId()), previous.expiresAt()));
    }

    @Transactional
    void logout(String value) {
        if (value == null) return;
        String digest = hash(value);
        lockRefreshOwner(digest).ifPresent(owner -> db.update("""
            UPDATE sessions SET revoked_at = COALESCE(revoked_at, now())
             WHERE user_id = ? AND id = (SELECT session_id FROM refresh_tokens WHERE token_hash = ?)
            """, owner, digest));
    }

    public List<String> activeRoles(SessionPrincipal principal) {
        return db.queryForList("""
            SELECT r.role FROM user_roles r JOIN sessions s ON r.user_id = s.user_id
              JOIN users u ON u.id = s.user_id AND NOT u.suspended
             WHERE s.user_id = ? AND s.id = ? AND s.revoked_at IS NULL AND s.expires_at > now()
             ORDER BY r.role
            """, String.class, principal.userId(), principal.sessionId());
    }

    Profile profile(UUID userId) {
        return db.query("""
            SELECT u.id, u.email, u.display_name, u.revision, u.created_at,
                   ARRAY(SELECT r.role FROM user_roles r WHERE r.user_id = u.id ORDER BY r.role) AS roles
              FROM users u WHERE u.id = ?
            """, (rs, index) -> new Profile(rs.getObject("id", UUID.class), rs.getString("email"),
                rs.getString("display_name"), rs.getLong("revision"), instant(rs, "created_at"),
                List.of((String[]) rs.getArray("roles").getArray())), userId)
            .stream().findFirst().orElseThrow(AuthFailure::invalidCredentials);
    }

    @Transactional
    Profile updateProfile(SessionPrincipal principal, String displayName, long revision) {
        lockActiveUser(principal);
        int changed = db.update("""
            UPDATE users SET display_name = ?, revision = revision + 1 WHERE id = ? AND revision = ?
            """, displayName.strip(), principal.userId(), revision);
        if (changed == 0) {
            throw new AuthFailure(HttpStatus.PRECONDITION_FAILED, "REVISION_MISMATCH", "Reload the current profile.");
        }
        return profile(principal.userId());
    }

    List<SessionSummary> sessions(SessionPrincipal principal) {
        return db.query("""
            SELECT id, created_at, refreshed_at, expires_at FROM sessions
             WHERE user_id = ? AND revoked_at IS NULL AND expires_at > now()
             ORDER BY created_at DESC, id DESC
            """, (rs, row) -> {
                UUID id = rs.getObject("id", UUID.class);
                return new SessionSummary(id, instant(rs, "created_at"), instant(rs, "refreshed_at"),
                    instant(rs, "expires_at"), id.equals(principal.sessionId()));
            }, principal.userId());
    }

    @Transactional
    void revokeSession(SessionPrincipal principal, UUID sessionId) {
        lockActiveUser(principal);
        if (revoke(principal.userId(), sessionId) == 0) {
            throw new AuthFailure(HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND", "Session not found.");
        }
    }

    @Transactional(readOnly = true, isolation = org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    Export export(SessionPrincipal principal) {
        return new Export(1, clock.instant(), profile(principal.userId()), sessions(principal),
            transactions.export(principal.userId()), documents.snapshot(principal.userId()), planning.snapshot(principal.userId()),
            virtualBank.snapshot(principal.userId()));
    }

    @Transactional
    void delete(SessionPrincipal principal, String password) {
        lockActiveUser(principal);
        String stored = db.queryForObject("SELECT password_hash FROM users WHERE id = ?", String.class,
            principal.userId());
        if (password.getBytes(StandardCharsets.UTF_8).length > 72 || !passwords.matches(password, stored)) {
            throw new AuthFailure(HttpStatus.FORBIDDEN, "PASSWORD_MISMATCH", "The password is incorrect.");
        }
        db.update("DELETE FROM users WHERE id = ?", principal.userId());
    }

    @Transactional
    Optional<ResetDelivery> requestReset(String email) {
        var matches = db.query("""
            SELECT id, email FROM users WHERE email = ? AND NOT suspended FOR UPDATE
            """, (rs, row) -> new ResetRecipient(rs.getObject("id", UUID.class), rs.getString("email")),
            normalizeEmail(email));
        if (matches.isEmpty()) return Optional.empty();
        ResetRecipient recipient = matches.getFirst();
        String value = AuthTokens.randomToken();
        db.update("""
            INSERT INTO password_reset_tokens (token_hash, user_id, expires_at) VALUES (?, ?, ?)
            ON CONFLICT (user_id) DO UPDATE SET token_hash = EXCLUDED.token_hash, expires_at = EXCLUDED.expires_at
            """, hash(value), recipient.id(), utc(clock.instant().plus(20, ChronoUnit.MINUTES)));
        return Optional.of(new ResetDelivery(recipient.email(), value));
    }

    @Transactional
    void confirmReset(String value, String newPassword) {
        validatePassword(newPassword);
        String digest = hash(value);
        var owner = db.query("""
            SELECT u.id FROM users u JOIN password_reset_tokens t ON t.user_id = u.id
             WHERE t.token_hash = ? AND NOT u.suspended FOR UPDATE OF u
            """, (rs, row) -> rs.getObject("id", UUID.class), digest).stream().findFirst();
        if (owner.isEmpty()) throw AuthFailure.invalidReset();
        int consumed = db.update("DELETE FROM password_reset_tokens WHERE token_hash = ? AND expires_at > now()", digest);
        if (consumed == 0) throw AuthFailure.invalidReset();
        db.update("UPDATE users SET password_hash = ?, revision = revision + 1 WHERE id = ?",
            passwords.encode(newPassword), owner.get());
        db.update("UPDATE sessions SET revoked_at = now() WHERE user_id = ? AND revoked_at IS NULL", owner.get());
    }

    private Optional<UUID> lockRefreshOwner(String digest) {
        return db.query("""
            SELECT u.id FROM users u JOIN sessions s ON s.user_id = u.id
             JOIN refresh_tokens r ON r.session_id = s.id
             WHERE r.token_hash = ? AND NOT u.suspended FOR UPDATE OF u
            """, (rs, row) -> rs.getObject("id", UUID.class), digest).stream().findFirst();
    }

    private void lockActiveUser(SessionPrincipal principal) {
        var locked = db.query("SELECT id FROM users WHERE id = ? FOR UPDATE",
            (rs, row) -> rs.getObject("id", UUID.class), principal.userId());
        if (locked.isEmpty() || activeRoles(principal).isEmpty()) throw AuthFailure.invalidCredentials();
    }

    private int revoke(UUID owner, UUID sessionId) {
        return db.update("""
            UPDATE sessions SET revoked_at = COALESCE(revoked_at, now()) WHERE user_id = ? AND id = ?
            """, owner, sessionId);
    }

    private SessionGrant createRefresh(SessionPrincipal principal, Instant expiresAt) {
        String value = AuthTokens.randomToken();
        db.update("INSERT INTO refresh_tokens (token_hash, session_id) VALUES (?, ?)",
            hash(value), principal.sessionId());
        return new SessionGrant(principal, value, expiresAt);
    }

    private static OffsetDateTime utc(Instant timestamp) {
        return timestamp.atOffset(ZoneOffset.UTC);
    }

    private static Instant instant(ResultSet rs, String field) throws SQLException {
        return rs.getObject(field, OffsetDateTime.class).toInstant();
    }

    record Profile(UUID id, String email, String displayName, long revision, Instant createdAt, List<String> roles) {}
    record SessionSummary(UUID id, Instant createdAt, Instant refreshedAt, Instant expiresAt, boolean current) {}
    record Export(int schemaVersion, Instant exportedAt, Profile profile, List<SessionSummary> sessions,
                  LedgerTransactions.Export financial, DocumentExport.Snapshot documentProcessing, PlanningExport.Snapshot planning,
                  VirtualBank.Snapshot simulation) {}
    record SessionGrant(SessionPrincipal principal, String refreshToken, Instant expiresAt) {}
    record ResetDelivery(String email, String token) {}
    private record Credential(UUID id, String hash, boolean suspended) {}
    private record RefreshRow(UUID sessionId, Instant expiresAt, boolean revoked, boolean consumed) {}
    private record ResetRecipient(UUID id, String email) {}
}
