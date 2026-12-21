package com.finguard.fraud;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.finguard.common.ApiFailure;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class FraudReviews {
    private static final String RECORD = """
        FROM fraud_evaluations f
        LEFT JOIN transactions t ON t.owner_id=f.owner_id AND t.id=f.ledger_id
        LEFT JOIN virtual_operations v ON v.owner_id=f.owner_id AND v.id=f.simulation_id
        """;
    private static final String OWNER_RECORD = """
        WHERE f.owner_id=? AND f.id=? AND (f.simulation_id IS NOT NULL)=?
          AND (v.id IS NOT NULL OR (t.id IS NOT NULL AND t.deleted_at IS NULL))
        """;
    private static final String CURRENT = "(v.id IS NOT NULL OR t.revision=f.revision)";

    private final JdbcTemplate db;

    private final ObjectMapper json;

    FraudReviews(JdbcTemplate db, ObjectMapper json) {
        this.db = db;
        this.json = json;
    }

    @Transactional(readOnly = true)
    History history(UUID owner, UUID id, boolean simulation, int offset) {
        List<Version> rows = db.query("""
            SELECT f.revision, f.method, f.classification, f.score, f.model_version,
                f.evaluated_at, f.reasons, f.model_explanation::text, r.verdict, r.reported_at,
                """ + CURRENT + " AS is_current " + RECORD + """
            LEFT JOIN fraud_feedback r ON r.owner_id=f.owner_id AND r.id=f.id AND r.revision=f.revision
            """ + OWNER_RECORD + " ORDER BY f.revision DESC LIMIT 26 OFFSET ?",
            (row, index) -> {
                var reasons = row.getArray("reasons");
                try {
                    return new Version(row.getLong("revision"), row.getBoolean("is_current"),
                        row.getString("method"), row.getString("classification"), row.getObject("score", Double.class),
                        row.getString("model_version"), instant(row.getTimestamp("evaluated_at")),
                        List.of((String[]) reasons.getArray()), row.getString("model_explanation"),
                        row.getString("verdict") == null ? null : new Feedback(
                            Verdict.valueOf(row.getString("verdict")), instant(row.getTimestamp("reported_at"))));
                } finally {
                    reasons.free();
                }
            }, owner, id, simulation, offset);
        if (rows.isEmpty() && (offset == 0 || !exists(owner, id, simulation))) throw missing();
        boolean more = rows.size() > 25;
        return new History((more ? rows.subList(0, 25) : rows).stream().map(version -> version.publicView(json)).toList(), more);
    }

    private boolean exists(UUID owner, UUID id, boolean simulation) {
        return Boolean.TRUE.equals(db.queryForObject("SELECT EXISTS (SELECT 1 " + RECORD + OWNER_RECORD + ")",
            Boolean.class, owner, id, simulation));
    }

    @Transactional
    Feedback report(UUID owner, UUID id, boolean simulation, long revision, Verdict verdict) {
        var versions = db.query("SELECT f.classification, " + CURRENT + " AS is_current " + RECORD + OWNER_RECORD
            + " AND f.revision=? FOR UPDATE OF f",
            (row, index) -> new ReportTarget(row.getBoolean("is_current"), "REVIEW".equals(row.getString("classification"))),
            owner, id, simulation, revision);
        if (versions.isEmpty()) {
            if (exists(owner, id, simulation)) throw stale();
            throw missing();
        }
        var existing = db.query("""
            SELECT verdict, reported_at FROM fraud_feedback WHERE owner_id=? AND id=? AND revision=?
            """, (row, index) -> new Feedback(Verdict.valueOf(row.getString(1)), row.getTimestamp(2).toInstant()),
            owner, id, revision);
        if (!existing.isEmpty()) {
            if (existing.getFirst().verdict() == verdict) return existing.getFirst();
            throw new ApiFailure(HttpStatus.CONFLICT, "FEEDBACK_ALREADY_RECORDED", "Feedback already exists for this revision.");
        }
        var target = versions.getFirst();
        if (!target.current()) throw stale();
        if (((verdict == Verdict.FALSE_POSITIVE || verdict == Verdict.CONFIRMED_FRAUD) && !target.alert())
                || (verdict == Verdict.MISSED_FRAUD && target.alert())) {
            throw new ApiFailure(HttpStatus.BAD_REQUEST, "INVALID_VERDICT", "Choose feedback that matches the review status.");
        }
        return db.queryForObject("""
            INSERT INTO fraud_feedback(owner_id,id,revision,verdict) VALUES (?,?,?,?) RETURNING reported_at
            """, (row, index) -> new Feedback(verdict, row.getTimestamp(1).toInstant()),
            owner, id, revision, verdict.name());
    }

    private static Instant instant(Timestamp value) {
        return value == null ? null : value.toInstant();
    }

    private static ApiFailure missing() {
        return new ApiFailure(HttpStatus.NOT_FOUND, "ASSESSMENT_NOT_FOUND", "This assessment could not be found.");
    }

    private static ApiFailure stale() {
        return new ApiFailure(HttpStatus.CONFLICT, "ASSESSMENT_CHANGED", "Refresh the assessment before reporting feedback.");
    }

    enum Verdict { GENUINE, CONFIRMED_FRAUD, FALSE_POSITIVE, MISSED_FRAUD }
    record Feedback(Verdict verdict, Instant reportedAt) {}
    record History(List<Explanation> items, boolean hasMore) {}
    record Explanation(long revision, boolean current, String method, String classification, Double score,
                       String modelVersion, Instant evaluatedAt, List<String> reasons, String explanationStatus,
                       List<String> rules, FraudInference.Attribution attribution, Feedback feedback) {}
    private record ReportTarget(boolean current, boolean alert) {}

    private record Version(long revision, boolean current, String method, String classification, Double score,
                           String modelVersion, Instant evaluatedAt, List<String> reasons, String attribution,
                           Feedback feedback) {
        Explanation publicView(ObjectMapper json) {
            var rules = reasons.stream().filter(reason -> "AMOUNT_ABOVE_HISTORY".equals(reason)
                || "RAPID_SIMULATED_ACTIVITY".equals(reason)).toList();
            String availability = evaluatedAt == null ? "PENDING" : attribution != null ? "ATTRIBUTED"
                : "RULES_ONLY".equals(method) ? "RULES_ONLY" : "UNAVAILABLE";
            return new Explanation(revision, current, method, classification, score, modelVersion, evaluatedAt,
                reasons, availability, rules, attribution == null ? null : parse(json, attribution), feedback);
        }
    }

    private static FraudInference.Attribution parse(ObjectMapper json, String attribution) {
        try {
            return json.readValue(attribution, FraudInference.Attribution.class);
        } catch (com.fasterxml.jackson.core.JsonProcessingException invalid) {
            throw new IllegalStateException("Stored attribution is invalid", invalid);
        }
    }
}
