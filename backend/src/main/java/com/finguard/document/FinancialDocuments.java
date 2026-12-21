package com.finguard.document;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.finguard.common.ApiFailure;
import com.finguard.finance.StatementLedger;
import com.finguard.security.SessionPrincipal;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class FinancialDocuments {
    private static final String METADATA = """
        SELECT id, file_name, kind, classification_evidence, fields::text, revision, created_at, expires_at
          FROM financial_documents WHERE owner_id = ? AND expires_at > now()
        """;
    private static final String DETAIL = """
        SELECT id, file_name, kind, classification_evidence, fields::text, revision, created_at, expires_at, extracted_text
          FROM financial_documents WHERE owner_id = ? AND expires_at > now()
        """;
    private static final TypeReference<List<ParserClient.Field>> FIELDS = new TypeReference<>() {};

    private final JdbcTemplate db;
    private final ObjectMapper json;
    private final StatementLedger ledger;

    FinancialDocuments(JdbcTemplate db, ObjectMapper json, StatementLedger ledger) {
        this.db = db;
        this.json = json;
        this.ledger = ledger;
    }

    @Transactional
    Detail create(SessionPrincipal principal, UploadFile file, ParserClient.DocumentResult parsed) {
        ledger.lock(principal);
        UUID owner = principal.userId();
        if (parsed.error() != null) {
            String code = ParseMessages.known(parsed.error());
            throw new ApiFailure(HttpStatus.UNPROCESSABLE_ENTITY, code, ParseMessages.detail(code));
        }
        db.update("DELETE FROM financial_documents WHERE owner_id = ? AND content_sha256 = ? AND expires_at <= now()",
            owner, file.sha256());
        var existing = db.query(DETAIL + " AND content_sha256 = ?", this::detail, owner, file.sha256());
        if (!existing.isEmpty()) return existing.getFirst();

        UUID id = UUID.randomUUID();
        db.update("""
            INSERT INTO financial_documents (id, owner_id, file_name, content_sha256, kind, classification_evidence,
                                             extracted_text, fields)
            VALUES (?, ?, ?, ?, ?, ?, ?, CAST(? AS jsonb))
            """, id, owner, file.name(), file.sha256(), parsed.kind().name(), parsed.classificationEvidence(),
            parsed.text(), encode(parsed.fields()));
        return get(owner, id);
    }

    @Transactional
    Detail correct(SessionPrincipal principal, UUID id, long revision, Correction correction) {
        ledger.lock(principal);
        UUID owner = principal.userId();
        Detail previous = get(owner, id);
        checkRevision(previous.metadata().revision(), revision);
        var originals = new HashMap<String, ParserClient.Field>();
        for (var field : previous.metadata().fields()) originals.put(field.name(), field);

        var names = new HashSet<String>();
        List<ParserClient.Field> values = new ArrayList<>();
        for (var value : correction.fields()) {
            if (!ParserClient.FIELD_NAMES.contains(value.name()) || !names.add(value.name())) {
                throw new ApiFailure(HttpStatus.BAD_REQUEST, "INVALID_FIELDS", "Use distinct supported document fields.");
            }
            String corrected = value.value().strip();
            var earlier = originals.get(value.name());
            values.add(earlier != null && earlier.value().equals(corrected) ? earlier
                : new ParserClient.Field(value.name(), corrected, "USER_CORRECTED"));
        }
        String evidence = correction.kind().name().equals(previous.metadata().kind())
            ? previous.metadata().classificationEvidence() : "USER_CORRECTED";
        int changed = db.update("""
            UPDATE financial_documents
               SET kind = ?, classification_evidence = ?, fields = CAST(? AS jsonb), revision = revision + 1
             WHERE id = ? AND owner_id = ? AND expires_at > now()
            """, correction.kind().name(), evidence, encode(values), id, owner);
        if (changed == 0) throw missing();
        return get(owner, id);
    }

    @Transactional
    void delete(SessionPrincipal principal, UUID id, long revision) {
        ledger.lock(principal);
        UUID owner = principal.userId();
        checkRevision(get(owner, id).metadata().revision(), revision);
        int deleted = db.update("DELETE FROM financial_documents WHERE id = ? AND owner_id = ?", id, owner);
        if (deleted == 0) throw missing();
    }

    Detail get(UUID owner, UUID id) {
        return db.query(DETAIL + " AND id = ?", this::detail, owner, id).stream().findFirst()
            .orElseThrow(FinancialDocuments::missing);
    }

    StatementImports.Page<Metadata> list(UUID owner, UUID before, int limit) {
        if (limit < 1 || limit > 100) {
            throw new ApiFailure(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "Page size must be from 1 to 100.");
        }
        List<Metadata> entries;
        String order = " ORDER BY created_at DESC, id DESC LIMIT ?";
        if (before == null) {
            entries = db.query(METADATA + order, this::metadata, owner, limit + 1);
        } else {
            var anchor = get(owner, before).metadata();
            entries = db.query(METADATA + " AND (created_at, id) < (?, ?)" + order, this::metadata,
                owner, anchor.createdAt().atOffset(ZoneOffset.UTC), anchor.id(), limit + 1);
        }
        return entries.size() <= limit ? new StatementImports.Page<>(entries, null)
            : new StatementImports.Page<>(entries.subList(0, limit), entries.get(limit - 1).id());
    }

    List<Detail> export(UUID owner) {
        return db.query(DETAIL + " ORDER BY created_at DESC, id DESC", this::detail, owner);
    }

    @Scheduled(fixedDelay = 300_000)
    void expire() {
        db.update("DELETE FROM financial_documents WHERE expires_at <= now()");
    }

    private Detail detail(ResultSet rs, int index) throws SQLException {
        return new Detail(metadata(rs, index), rs.getString("extracted_text"));
    }

    private Metadata metadata(ResultSet rs, int index) throws SQLException {
        String kind = rs.getString("kind");
        List<ParserClient.Field> fields = decode(rs.getString("fields"));
        String summary = switch (kind) {
            case "BANK_STATEMENT" -> "Bank statement";
            case "CREDIT_CARD_STATEMENT" -> "Credit card statement";
            case "SALARY_SLIP" -> "Salary slip";
            case "INVOICE" -> "Invoice";
            case "RECEIPT" -> "Receipt";
            case "LOAN" -> "Loan document";
            default -> "Unclassified text document";
        };
        if (!fields.isEmpty()) {
            summary += " · " + fields.stream().map(field -> field.name() + " " + field.value())
                .collect(java.util.stream.Collectors.joining(" · "));
        }
        return new Metadata(rs.getObject("id", UUID.class), rs.getString("file_name"), kind,
            rs.getString("classification_evidence"), fields, summary, rs.getLong("revision"),
            rs.getObject("created_at", OffsetDateTime.class).toInstant(),
            rs.getObject("expires_at", OffsetDateTime.class).toInstant());
    }

    private List<ParserClient.Field> decode(String value) {
        try {
            return json.readValue(value, FIELDS);
        } catch (JsonProcessingException invalid) {
            throw new IllegalStateException("Invalid stored document fields", invalid);
        }
    }

    private String encode(List<ParserClient.Field> fields) {
        try {
            return json.writeValueAsString(fields);
        } catch (JsonProcessingException invalid) {
            throw new IllegalStateException("Unable to serialize document fields", invalid);
        }
    }

    private static ApiFailure missing() {
        return new ApiFailure(HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND", "Document not found.");
    }

    private static void checkRevision(long actual, long proposed) {
        if (actual != proposed) {
            throw new ApiFailure(HttpStatus.PRECONDITION_FAILED, "REVISION_MISMATCH", "Reload the document.");
        }
    }

    record Metadata(UUID id, String fileName, String kind, String classificationEvidence, List<ParserClient.Field> fields,
                    String summary, long revision, Instant createdAt, Instant expiresAt) {}
    record Detail(Metadata metadata, String extractedText) {}
    record Correction(@NotNull ParserClient.DocumentKind kind, @NotNull @Size(max = 5) List<@NotNull @Valid FieldInput> fields) {}
    record FieldInput(@NotBlank @Size(max = 16) String name, @NotBlank @Size(max = 160) String value) {}
}
