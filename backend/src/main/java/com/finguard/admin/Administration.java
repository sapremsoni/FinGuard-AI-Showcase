package com.finguard.admin;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import com.finguard.auth.IdentityService;
import com.finguard.common.ApiFailure;
import com.finguard.security.SessionPrincipal;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
class Administration {
    record Page<T>(List<T> items, String nextCursor) {}
    record User(UUID id, boolean suspended, boolean administrator, OffsetDateTime createdAt) {}
    record Audit(String id, UUID actorId, UUID subjectId, String action, String reason, String traceId,
                 OffsetDateTime createdAt) {}
    record Fraud(String ledger, String classification, String method, String modelVersion, long count) {}
    record Imports(String status, long count) {}
    record Statistics(List<Fraud> fraud, List<Imports> imports) {}

    private static final String USERS = """
        SELECT u.id, u.suspended, u.created_at,
            EXISTS (SELECT 1 FROM user_roles r WHERE r.user_id=u.id AND r.role='ADMIN') AS administrator
        FROM users u
        """;
    private final JdbcTemplate db;
    private final IdentityService identity;

    Administration(JdbcTemplate db, IdentityService identity) {
        this.db = db;
        this.identity = identity;
    }

    Page<User> users(UUID before, UUID id, int limit) {
        var items = db.query(USERS + """
            WHERE (?::uuid IS NULL OR u.id<?) AND (?::uuid IS NULL OR u.id=?) ORDER BY u.id DESC LIMIT ?
            """, Administration::user, before, before, id, id, limit + 1);
        return page(items, limit, item -> item.id().toString());
    }

    Page<Audit> audit(Long before, int limit) {
        var items = db.query("""
            SELECT id,actor_id,subject_id,action,reason,trace_id,created_at FROM audit_logs
            WHERE (?::bigint IS NULL OR id<?) ORDER BY id DESC LIMIT ?
            """, (row, index) -> new Audit(row.getString("id"), row.getObject("actor_id", UUID.class),
                row.getObject("subject_id", UUID.class), row.getString("action"), row.getString("reason"),
                row.getString("trace_id"), row.getObject("created_at", OffsetDateTime.class)), before, before, limit + 1);
        return page(items, limit, Audit::id);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Statistics statistics() {
        var fraud = db.query("""
            SELECT CASE WHEN simulation_id IS NULL THEN 'FINANCIAL' ELSE 'SIMULATOR' END AS ledger,
                coalesce(classification,'PENDING') AS classification, method, model_version, count(*) AS total
            FROM fraud_evaluations GROUP BY 1,2,3,4 ORDER BY 1,2,3,4
            """, (row, index) -> new Fraud(row.getString("ledger"), row.getString("classification"),
                row.getString("method"), row.getString("model_version"), row.getLong("total")));
        var imports = db.query("""
            SELECT status,count(*) AS total FROM statement_imports GROUP BY status ORDER BY status
            """, (row, index) -> new Imports(row.getString("status"), row.getLong("total")));
        return new Statistics(fraud, imports);
    }

    @Transactional
    public User status(SessionPrincipal actor, UUID id, boolean suspended, String reason, String traceId) {
        db.queryForList("SELECT id FROM users WHERE id IN (?,?) ORDER BY id FOR UPDATE", UUID.class, actor.userId(), id);
        if (!identity.activeRoles(actor).contains("ADMIN")) {
            throw new ApiFailure(HttpStatus.FORBIDDEN, "FORBIDDEN", "Administrator access is required.");
        }
        var target = db.query(USERS + "WHERE u.id=?", Administration::user, id).stream().findFirst()
            .orElseThrow(() -> new ApiFailure(HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND", "User not found."));
        if (target.administrator()) {
            throw new ApiFailure(HttpStatus.CONFLICT, "PROTECTED_ADMIN", "Administrator accounts cannot be changed here.");
        }
        if (target.suspended() == suspended) return target;
        db.update("UPDATE users SET suspended=? WHERE id=?", suspended, id);
        if (suspended) {
            db.update("UPDATE sessions SET revoked_at=clock_timestamp() WHERE user_id=? AND revoked_at IS NULL", id);
            db.update("DELETE FROM password_reset_tokens WHERE user_id=?", id);
        }
        db.update("""
            INSERT INTO audit_logs(actor_id,subject_id,action,reason,trace_id) VALUES (?,?,?,?,?)
            """, actor.userId(), id, suspended ? "SUSPEND" : "REACTIVATE", reason, traceId);
        return new User(target.id(), suspended, false, target.createdAt());
    }

    private static User user(ResultSet row, int index) throws SQLException {
        return new User(row.getObject("id", UUID.class), row.getBoolean("suspended"),
            row.getBoolean("administrator"), row.getObject("created_at", OffsetDateTime.class));
    }

    private static <T> Page<T> page(List<T> rows, int limit, java.util.function.Function<T, String> cursor) {
        return rows.size() <= limit ? new Page<>(rows, null)
            : new Page<>(rows.subList(0, limit), cursor.apply(rows.get(limit - 1)));
    }
}
