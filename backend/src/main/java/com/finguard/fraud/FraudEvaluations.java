package com.finguard.fraud;

import java.sql.Array;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class FraudEvaluations {
    private final JdbcTemplate db;
    private final FraudInference inference;
    private final ObjectMapper json;

    FraudEvaluations(JdbcTemplate db, FraudInference inference, ObjectMapper json) {
        this.db = db;
        this.inference = inference;
        this.json = json;
    }

    private static final String ENTRIES = """
        FROM fraud_evaluations f
        LEFT JOIN transactions t ON t.owner_id=f.owner_id AND t.id=f.ledger_id
        LEFT JOIN financial_accounts a ON a.owner_id=t.owner_id AND a.id=t.account_id
        LEFT JOIN virtual_operations v ON v.owner_id=f.owner_id AND v.id=f.simulation_id
        """;
    private static final String CURRENT = """
        (v.id IS NOT NULL OR (t.id IS NOT NULL AND t.deleted_at IS NULL AND t.revision=f.revision))
        """;
    private static final String LEDGER_HISTORY = """
        SELECT count(*), avg(p.amount)::double precision, 0
        FROM transactions t JOIN transactions p ON p.owner_id=t.owner_id AND p.account_id=t.account_id
            AND p.posted_on<t.posted_on AND p.deleted_at IS NULL
        WHERE t.owner_id=? AND t.id=?
        """;
    private static final String SIMULATION_HISTORY = """
        SELECT count(*), avg(p.amount)::double precision,
            count(*) FILTER (WHERE p.created_at >= v.created_at - interval '1 hour')
        FROM virtual_operations v JOIN virtual_operations p ON p.owner_id=v.owner_id
            AND coalesce(p.source_id,p.destination_id)=coalesce(v.source_id,v.destination_id)
            AND p.created_at<v.created_at
        WHERE v.owner_id=? AND v.id=?
        """;

    @Transactional
    boolean evaluateNext() {
        var pending = db.query("""
            SELECT f.owner_id, f.id, f.revision, f.simulation_id IS NOT NULL AS simulation,
                coalesce(v.amount,t.amount)::double precision AS amount, coalesce(v.currency,a.currency) AS currency,
                """ + CURRENT + " AS current " + ENTRIES + """
            WHERE f.evaluated_at IS NULL ORDER BY f.queued_at, f.owner_id, f.id, f.revision
            LIMIT 1 FOR UPDATE OF f SKIP LOCKED
            """, (row, index) -> new Pending(row.getObject("owner_id", UUID.class), row.getObject("id", UUID.class),
                row.getLong("revision"), row.getBoolean("simulation"), row.getDouble("amount"),
                row.getString("currency"), row.getBoolean("current")));
        if (pending.isEmpty()) return false;
        Pending entry = pending.getFirst();
        if (!entry.current()) {
            return save(entry, "UNABLE", "UNABLE", null, null, List.of("RECORD_SUPERSEDED"), null);
        }

        History history = db.queryForObject(entry.simulation() ? SIMULATION_HISTORY : LEDGER_HISTORY,
            (row, index) -> new History(row.getLong(1), row.getDouble(2), row.getLong(3)), entry.owner(), entry.id());
        var reasons = new ArrayList<String>();
        double ratio = history.count() == 0 ? 0 : entry.amount() / history.mean();
        boolean enoughHistory = history.count() >= 3;
        if (enoughHistory && ratio >= 5) reasons.add("AMOUNT_ABOVE_HISTORY");
        if (history.lastHour() >= 5) reasons.add("RAPID_SIMULATED_ACTIVITY");
        boolean alert = !reasons.isEmpty();

        if (enoughHistory && "INR".equals(entry.currency()) && entry.amount() <= 1e12 && ratio <= 1e12) {
            var scored = inference.score(entry.amount(), ratio, history.count());
            if (scored.isPresent()) {
                var model = scored.get();
                if (model.supervisedFlag()) reasons.add("SUPERVISED_MODEL_FLAG");
                if (model.isolationFlag()) reasons.add("ISOLATION_FOREST_FLAG");
                return save(entry, "MODEL_AND_RULES", reasons.isEmpty() ? "REGULAR" : "REVIEW",
                    model.score(), model.modelVersion(), reasons,
                    inference.explain(entry.amount(), ratio, history.count(), model)
                        .map(json::valueToTree).map(Object::toString).orElse(null));
            }
            reasons.add("ML_UNAVAILABLE");
        } else if (enoughHistory) {
            reasons.add("MODEL_INPUT_OUT_OF_SCOPE");
        }

        if (enoughHistory || alert) {
            return save(entry, "RULES_ONLY", alert ? "REVIEW" : "REGULAR", null, null, reasons, null);
        }
        reasons.add("INSUFFICIENT_HISTORY");
        return save(entry, "UNABLE", "UNABLE", null, null, reasons, null);
    }

    private boolean save(Pending entry, String method, String classification, Double score, String version,
                         List<String> reasons, String explanation) {
        // The notification trigger references the owner. Skip a busy owner while holding the
        // assessment row so an account deletion can complete its cascade.
        if ("REVIEW".equals(classification) && db.queryForList(
                "SELECT id FROM users WHERE id=? FOR KEY SHARE SKIP LOCKED", UUID.class, entry.owner()).isEmpty()) {
            return false;
        }
        db.update(connection -> {
            var statement = connection.prepareStatement("""
                UPDATE fraud_evaluations SET evaluated_at=clock_timestamp(), method=?, classification=?,
                    score=?, model_version=?, reasons=?, model_explanation=CAST(? AS jsonb) WHERE owner_id=? AND id=? AND revision=?
                """);
            statement.setString(1, method);
            statement.setString(2, classification);
            statement.setObject(3, score);
            statement.setString(4, version);
            statement.setArray(5, connection.createArrayOf("text", reasons.toArray(String[]::new)));
            statement.setString(6, explanation);
            statement.setObject(7, entry.owner());
            statement.setObject(8, entry.id());
            statement.setLong(9, entry.revision());
            return statement;
        });
        return true;
    }

    public record AlertCounts(long review, long regular, long unable, long pending) {}

    public AlertCounts counts(UUID owner, boolean simulation, java.time.LocalDate from,
                              java.time.LocalDate to, String currency) {
        return db.queryForObject("""
            SELECT count(*) FILTER (WHERE f.classification='REVIEW'),
                count(*) FILTER (WHERE f.classification='REGULAR'),
                count(*) FILTER (WHERE f.classification='UNABLE'),
                count(*) FILTER (WHERE f.evaluated_at IS NULL)
            """ + ENTRIES + " WHERE f.owner_id=? AND " + CURRENT + """
              AND (f.simulation_id IS NOT NULL)=? AND coalesce(v.currency,a.currency)=?
              AND coalesce((v.created_at AT TIME ZONE 'UTC')::date,t.posted_on)>=?
              AND coalesce((v.created_at AT TIME ZONE 'UTC')::date,t.posted_on)<?
            """, (row, index) -> new AlertCounts(row.getLong(1), row.getLong(2), row.getLong(3), row.getLong(4)),
            owner, simulation, currency, from, to);
    }

    List<Assessment> list(UUID owner, boolean simulation, int offset) {
        return db.query("""
            SELECT f.id, CASE WHEN v.id IS NOT NULL THEN 'SIMULATION' ELSE t.source END AS source,
                coalesce(v.kind,t.merchant) AS description, coalesce(v.amount,t.amount)::text AS amount,
                coalesce(v.currency,a.currency) AS currency,
                coalesce(v.created_at::text,t.posted_on::text) AS activity_date,
                f.method, f.classification, f.score, f.model_version, f.evaluated_at, f.reasons
            """ + ENTRIES + " WHERE f.owner_id=? AND " + CURRENT + """
                AND (f.simulation_id IS NOT NULL)=?
                ORDER BY f.queued_at DESC, f.id DESC, f.revision DESC LIMIT 26 OFFSET ?
            """, (row, index) -> {
                Timestamp evaluated = row.getTimestamp("evaluated_at");
                Array reasons = row.getArray("reasons");
                try {
                    return new Assessment(row.getObject("id", UUID.class), row.getString("source"),
                        row.getString("description"), row.getString("amount"), row.getString("currency"),
                        row.getString("activity_date"), row.getString("method"), row.getString("classification"),
                        row.getObject("score", Double.class), row.getString("model_version"),
                        evaluated == null ? null : evaluated.toInstant(), List.of((String[]) reasons.getArray()));
                } finally {
                    reasons.free();
                }
            }, owner, simulation, offset);
    }

    record Assessment(UUID id, String source, String description, String amount, String currency, String activityDate,
                      String method, String classification, Double score, String modelVersion, Instant evaluatedAt,
                      List<String> reasons) {}
    private record Pending(UUID owner, UUID id, long revision, boolean simulation, double amount, String currency,
                           boolean current) {}
    private record History(long count, double mean, long lastHour) {}
}
