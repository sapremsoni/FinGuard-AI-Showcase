package com.finguard.document;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import com.finguard.common.ApiFailure;
import com.finguard.finance.StatementLedger;
import com.finguard.finance.StatementLedger.Prepared;
import com.finguard.security.SessionPrincipal;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class StatementImports {
    private static final String JOBS = """
        SELECT j.*, a.currency, counts.ready, counts.invalid, counts.duplicate, counts.imported, counts.skipped
          FROM statement_imports j
          JOIN financial_accounts a ON a.owner_id = j.owner_id AND a.id = j.account_id
          CROSS JOIN LATERAL (
              SELECT count(*) FILTER (WHERE status = 'READY') AS ready,
                     count(*) FILTER (WHERE status = 'INVALID') AS invalid,
                     count(*) FILTER (WHERE status = 'DUPLICATE') AS duplicate,
                     count(*) FILTER (WHERE status = 'IMPORTED') AS imported,
                     count(*) FILTER (WHERE status = 'SKIPPED') AS skipped
                FROM statement_import_rows WHERE owner_id = j.owner_id AND import_id = j.id
          ) counts
         WHERE j.owner_id = ?
        """;
    private static final String ROWS = """
        SELECT r.*, c.name AS category_name, t.id AS transaction_id
          FROM statement_import_rows r
          LEFT JOIN transaction_categories c ON c.owner_id = r.owner_id AND c.id = r.category_id
          LEFT JOIN transactions t ON t.owner_id = r.owner_id AND t.import_row_id = r.id
         WHERE r.owner_id = ? AND r.import_id = ? ORDER BY r.row_number
        """;

    private final JdbcTemplate db;
    private final StatementLedger ledger;
    private final Clock clock;

    StatementImports(JdbcTemplate db, StatementLedger ledger, Clock clock) {
        this.db = db;
        this.ledger = ledger;
        this.clock = clock;
    }

    @Transactional
    Job stage(SessionPrincipal principal, UUID accountId, UploadFile file, ParserClient.StatementResult parsed) {
        ledger.lock(principal);
        UUID owner = principal.userId();
        var target = ledger.target(owner, accountId);
        expireForAccount(owner, accountId);
        var existing = db.query(JOBS + """
             AND j.account_id = ? AND j.content_sha256 = ? AND j.status IN ('READY', 'CONFIRMED')
            """, StatementImports::jobRow, owner, accountId, file.sha256());
        if (!existing.isEmpty()) return existing.getFirst();

        UUID id = UUID.randomUUID();
        String error = parsed.error() == null ? null : ParseMessages.known(parsed.error());
        db.update("""
            INSERT INTO statement_imports (id, owner_id, account_id, file_name, file_type, content_sha256,
                                           layout, status, error_code, total_rows)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """, id, owner, accountId, file.name(), file.kind().name(), file.sha256(), error == null ? parsed.layout() : null,
            error == null ? "READY" : "FAILED", error, error == null ? parsed.rows().size() : 0);
        if (error == null) {
            var matchingKeys = new HashSet<MatchKey>();
            var referenceKeys = new HashSet<MatchKey>();
            db.batchUpdate("""
                INSERT INTO statement_import_rows (id, owner_id, import_id, row_number, posted_on, direction,
                                                   amount, merchant, source_ref, category_id, status, issue)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, parsed.rows(), 100, (statement, row) -> {
                Prepared prepared = null;
                String issue = row.error() == null ? null : ParseMessages.known(row.error());
                String status = issue == null ? "READY" : "INVALID";
                if (issue == null) {
                    try {
                        prepared = ledger.prepare(owner, target, row.postedOn(), row.direction(), row.amount(),
                            row.merchant(), row.reference(), row.currency());
                        var match = new MatchKey(prepared.postedOn(), prepared.direction(), prepared.amount(),
                            prepared.merchant().toLowerCase(Locale.ROOT));
                        boolean repeated = !matchingKeys.add(match);
                        if (prepared.reference() != null) {
                            repeated |= !referenceKeys.add(new MatchKey(prepared.postedOn(), prepared.direction(),
                                prepared.amount(), prepared.reference()));
                        }
                        if (repeated || ledger.matches(owner, target.id(), prepared)) {
                            status = "DUPLICATE";
                            issue = "MATCHING_ENTRY";
                        }
                    } catch (StatementLedger.InvalidRow invalid) {
                        status = "INVALID";
                        issue = invalid.code;
                    }
                }
                statement.setObject(1, UUID.randomUUID());
                statement.setObject(2, owner);
                statement.setObject(3, id);
                statement.setInt(4, row.number());
                statement.setObject(5, prepared == null ? null : prepared.postedOn());
                statement.setString(6, prepared == null ? null : prepared.direction());
                statement.setBigDecimal(7, prepared == null ? null : prepared.amount());
                statement.setString(8, prepared == null ? null : prepared.merchant());
                statement.setString(9, prepared == null ? null : prepared.reference());
                statement.setObject(10, prepared == null ? null : prepared.categoryId());
                statement.setString(11, status);
                statement.setString(12, issue);
            });
        }
        return get(owner, id);
    }

    @Transactional
    Job confirm(SessionPrincipal principal, UUID id, long revision, String key, Confirmation selection) {
        if (key == null || !key.matches("[A-Za-z0-9._:-]{1,128}")) {
            throw invalid("Provide a valid Idempotency-Key for confirmation.");
        }
        var selected = new HashSet<>(selection.rowIds());
        if (selected.size() != selection.rowIds().size()) throw invalid("Select each row once.");
        String canonical = selected.stream().sorted().map(UUID::toString).reduce((a, b) -> a + "," + b).orElse("");
        String selectionHash = UploadFile.digest(canonical.getBytes(StandardCharsets.US_ASCII));

        ledger.lock(principal);
        UUID owner = principal.userId();
        var stored = db.query("""
            SELECT status, confirmation_key, selection_sha256 FROM statement_imports
             WHERE owner_id = ? AND id = ? FOR UPDATE
            """, (rs, i) -> new ConfirmationState(rs.getString(1), rs.getString(2), rs.getString(3)),
            owner, id).stream().findFirst().orElseThrow(StatementImports::missing);
        if ("CONFIRMED".equals(stored.status())) {
            if (key.equals(stored.key()) && selectionHash.equals(stored.hash())) return get(owner, id);
            throw new ApiFailure(HttpStatus.CONFLICT, "IMPORT_ALREADY_CONFIRMED", "This import has already been confirmed.");
        }
        Job job = get(owner, id);
        if ("EXPIRED".equals(job.status()) || "READY".equals(job.status()) && !job.expiresAt().isAfter(clock.instant())) {
            throw new ApiFailure(HttpStatus.GONE, "IMPORT_EXPIRED", "This preview expired. Upload the file again.");
        }
        if (job.revision() != revision) {
            throw new ApiFailure(HttpStatus.PRECONDITION_FAILED, "REVISION_MISMATCH", "Reload the import preview.");
        }
        if (!"READY".equals(job.status())) throw invalid("Only a ready preview can be confirmed.");
        ledger.target(owner, job.accountId());
        var eligible = db.query("""
            SELECT id, posted_on, direction, amount, merchant, source_ref, category_id FROM statement_import_rows
             WHERE owner_id = ? AND import_id = ? AND status = 'READY' ORDER BY row_number
            """, (rs, i) -> new Eligible(rs.getObject("id", UUID.class), new Prepared(
                rs.getObject("posted_on", LocalDate.class), rs.getString("direction"), rs.getBigDecimal("amount"),
                rs.getString("merchant"), rs.getString("source_ref"), rs.getObject("category_id", UUID.class))),
            owner, id);
        var eligibleIds = eligible.stream().map(Eligible::id).collect(java.util.stream.Collectors.toSet());
        if (!eligibleIds.containsAll(selected)) throw invalid("Confirm only eligible rows from this preview.");

        for (var row : eligible) {
            if (!selected.contains(row.id())) {
                mark(owner, row.id(), "SKIPPED", "NOT_SELECTED", row.prepared().categoryId());
            } else if (ledger.matches(owner, job.accountId(), row.prepared())) {
                mark(owner, row.id(), "DUPLICATE", "MATCHING_ENTRY", row.prepared().categoryId());
            } else {
                var posted = ledger.append(owner, job.accountId(), row.id(), row.prepared());
                mark(owner, row.id(), "IMPORTED", null, posted.categoryId());
            }
        }
        db.update("""
            UPDATE statement_imports
               SET status = 'CONFIRMED', revision = revision + 1, confirmed_at = now(),
                   confirmation_key = ?, selection_sha256 = ?
             WHERE owner_id = ? AND id = ?
            """, key, selectionHash, owner, id);
        return get(owner, id);
    }

    Job get(UUID owner, UUID id) {
        return db.query(JOBS + " AND j.id = ?", StatementImports::jobRow, owner, id)
            .stream().findFirst().orElseThrow(StatementImports::missing);
    }

    Page<Job> list(UUID owner, UUID before, int limit) {
        return page(owner, before, limit);
    }

    List<Row> rows(UUID owner, UUID id) {
        Job job = get(owner, id);
        if ("EXPIRED".equals(job.status()) || ("READY".equals(job.status()) && !job.expiresAt().isAfter(clock.instant()))) {
            throw new ApiFailure(HttpStatus.GONE, "IMPORT_EXPIRED", "This preview expired. Upload the file again.");
        }
        return db.query(ROWS, StatementImports::row, owner, id);
    }

    Export export(UUID owner) {
        return new Export(db.query(JOBS + " ORDER BY j.created_at DESC, j.id DESC", StatementImports::jobRow, owner));
    }

    @Scheduled(fixedDelay = 300_000)
    @Transactional
    void expire() {
        db.update("""
            WITH owners AS MATERIALIZED (
                SELECT u.id FROM users u WHERE EXISTS (
                    SELECT 1 FROM statement_imports j WHERE j.owner_id=u.id AND j.status='READY' AND j.expires_at<=now()
                ) ORDER BY u.id FOR KEY SHARE OF u SKIP LOCKED
            )
            UPDATE statement_imports j SET status='EXPIRED', revision=j.revision+1
            FROM owners WHERE j.owner_id=owners.id AND j.status='READY' AND j.expires_at<=now()
            """);
        db.update("""
            DELETE FROM statement_import_rows r USING statement_imports j
             WHERE r.owner_id = j.owner_id AND r.import_id = j.id AND j.status = 'EXPIRED'
            """);
    }

    private void expireForAccount(UUID owner, UUID account) {
        db.update("""
            UPDATE statement_imports SET status = 'EXPIRED', revision = revision + 1
             WHERE owner_id = ? AND account_id = ? AND status = 'READY' AND expires_at <= now()
            """, owner, account);
        db.update("""
            DELETE FROM statement_import_rows r USING statement_imports j
             WHERE r.owner_id = j.owner_id AND r.import_id = j.id AND j.status = 'EXPIRED'
               AND j.owner_id = ? AND j.account_id = ?
            """, owner, account);
    }

    private Page<Job> page(UUID owner, UUID before, int limit) {
        if (limit < 1 || limit > 100) throw invalid("Page size must be from 1 to 100.");
        List<Job> jobs;
        String order = " ORDER BY j.created_at DESC, j.id DESC LIMIT ?";
        if (before != null) {
            Job anchor = get(owner, before);
            jobs = db.query(JOBS + " AND (j.created_at, j.id) < (?, ?)" + order, StatementImports::jobRow,
                owner, anchor.createdAt().atOffset(ZoneOffset.UTC), anchor.id(), limit + 1);
        } else {
            jobs = db.query(JOBS + order, StatementImports::jobRow, owner, limit + 1);
        }
        return jobs.size() <= limit ? new Page<>(jobs, null) : new Page<>(jobs.subList(0, limit), jobs.get(limit - 1).id());
    }

    private void mark(UUID owner, UUID id, String status, String issue, UUID category) {
        db.update("UPDATE statement_import_rows SET status = ?, issue = ?, category_id = ? WHERE owner_id = ? AND id = ?",
            status, issue, category, owner, id);
    }

    private static Job jobRow(ResultSet rs, int index) throws SQLException {
        String error = rs.getString("error_code");
        return new Job(rs.getObject("id", UUID.class), rs.getObject("account_id", UUID.class), rs.getString("currency"),
            rs.getString("file_name"), rs.getString("file_type"), rs.getString("layout"), rs.getString("status"),
            error, ParseMessages.detail(error), rs.getLong("revision"), rs.getInt("total_rows"), rs.getInt("ready"),
            rs.getInt("invalid"), rs.getInt("duplicate"), rs.getInt("imported"), rs.getInt("skipped"),
            instant(rs, "created_at"), instant(rs, "expires_at"), instant(rs, "confirmed_at"));
    }

    private static Row row(ResultSet rs, int index) throws SQLException {
        BigDecimal amount = rs.getBigDecimal("amount");
        String issue = rs.getString("issue");
        return new Row(rs.getObject("id", UUID.class), rs.getInt("row_number"),
            rs.getObject("posted_on", LocalDate.class), rs.getString("direction"),
            amount == null ? null : amount.stripTrailingZeros().toPlainString(), rs.getString("merchant"),
            rs.getString("source_ref"), rs.getString("category_name"), rs.getString("status"),
            issue, ParseMessages.detail(issue), rs.getObject("transaction_id", UUID.class));
    }

    private static Instant instant(ResultSet rs, String name) throws SQLException {
        var value = rs.getObject(name, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }

    private static ApiFailure missing() {
        return new ApiFailure(HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND", "Statement import not found.");
    }

    private static ApiFailure invalid(String message) {
        return new ApiFailure(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", message);
    }

    record Job(UUID id, UUID accountId, String currency, String fileName, String fileType, String layout,
               String status, String errorCode, String error, long revision, int totalRows, int ready,
               int invalid, int duplicate, int imported, int skipped, Instant createdAt, Instant expiresAt,
               Instant confirmedAt) {}
    record Row(UUID id, int number, LocalDate postedOn, String direction, String amount, String merchant,
               String reference, String category, String status, String issueCode, String issue, UUID transactionId) {}
    record Page<T>(List<T> items, UUID nextCursor) {}
    record Export(List<Job> imports) {}
    record Confirmation(@NotEmpty @Size(max = 500) List<@NotNull UUID> rowIds) {}
    private record Eligible(UUID id, Prepared prepared) {}
    private record MatchKey(LocalDate date, String direction, BigDecimal amount, String text) {}
    private record ConfirmationState(String status, String key, String hash) {}
}
