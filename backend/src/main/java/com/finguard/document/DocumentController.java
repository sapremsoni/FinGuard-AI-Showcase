package com.finguard.document;

import java.net.URI;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.finguard.auth.AuthLimits;
import com.finguard.common.ApiFailure;
import com.finguard.finance.StatementLedger;
import com.finguard.security.SessionPrincipal;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/v1")
class DocumentController {
    private final StatementImports imports;
    private final FinancialDocuments documents;
    private final StatementLedger ledger;
    private final ParserClient parser;
    private final AuthLimits limits;

    DocumentController(StatementImports imports, FinancialDocuments documents, StatementLedger ledger,
                       ParserClient parser, AuthLimits limits) {
        this.imports = imports;
        this.documents = documents;
        this.ledger = ledger;
        this.parser = parser;
        this.limits = limits;
    }

    @PostMapping(value = "/imports", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    ResponseEntity<StatementImports.Job> uploadStatement(@AuthenticationPrincipal SessionPrincipal principal,
            @RequestParam UUID accountId, @RequestParam(defaultValue = "AUTO") ParserClient.Profile profile,
            @RequestParam MultipartFile file) {
        ledger.target(principal.userId(), accountId);
        limits.check("statement-upload", principal.userId().toString(), 12, 60);
        var upload = UploadFile.load(file, false);
        var job = imports.stage(principal, accountId, upload, parser.statement(upload, profile));
        return ResponseEntity.created(URI.create("/api/v1/imports/" + job.id())).eTag(tag(job.revision())).body(job);
    }

    @GetMapping("/imports")
    StatementImports.Page<StatementImports.Job> imports(@AuthenticationPrincipal SessionPrincipal principal,
            @RequestParam(required = false) UUID before, @RequestParam(defaultValue = "25") int limit) {
        return imports.list(principal.userId(), before, limit);
    }

    @GetMapping("/imports/{id}")
    ResponseEntity<StatementImports.Job> importDetails(@AuthenticationPrincipal SessionPrincipal principal,
            @PathVariable UUID id) {
        var job = imports.get(principal.userId(), id);
        return ResponseEntity.ok().eTag(tag(job.revision())).body(job);
    }

    @GetMapping("/imports/{id}/rows")
    Map<String, List<StatementImports.Row>> rows(@AuthenticationPrincipal SessionPrincipal principal,
            @PathVariable UUID id) {
        return Map.of("items", imports.rows(principal.userId(), id));
    }

    @GetMapping("/imports/{id}/errors")
    ResponseEntity<ErrorReport> errors(@AuthenticationPrincipal SessionPrincipal principal, @PathVariable UUID id) {
        var job = imports.get(principal.userId(), id);
        var rows = imports.rows(principal.userId(), id).stream()
            .filter(row -> "INVALID".equals(row.status()) || "DUPLICATE".equals(row.status()))
            .map(row -> new ErrorRow(row.number(), row.status(), row.issueCode(), row.issue())).toList();
        return ResponseEntity.ok().header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"import-errors.json\"")
            .body(new ErrorReport(job.id(), job.errorCode(), job.error(), rows));
    }

    @PostMapping("/imports/{id}/confirm")
    ResponseEntity<StatementImports.Job> confirm(@AuthenticationPrincipal SessionPrincipal principal, @PathVariable UUID id,
            @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String version,
            @RequestHeader(value = "Idempotency-Key", required = false) String key,
            @Valid @RequestBody StatementImports.Confirmation selection) {
        var job = imports.confirm(principal, id, revision(version), key, selection);
        return ResponseEntity.ok().eTag(tag(job.revision())).body(job);
    }

    @PostMapping(value = "/documents", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    ResponseEntity<FinancialDocuments.Detail> uploadDocument(@AuthenticationPrincipal SessionPrincipal principal,
            @RequestParam MultipartFile file) {
        limits.check("document-upload", principal.userId().toString(), 12, 60);
        var upload = UploadFile.load(file, true);
        var result = documents.create(principal, upload, parser.document(upload));
        return ResponseEntity.created(URI.create("/api/v1/documents/" + result.metadata().id()))
            .eTag(tag(result.metadata().revision())).body(result);
    }

    @GetMapping("/documents")
    StatementImports.Page<FinancialDocuments.Metadata> documents(@AuthenticationPrincipal SessionPrincipal principal,
            @RequestParam(required = false) UUID before, @RequestParam(defaultValue = "25") int limit) {
        return documents.list(principal.userId(), before, limit);
    }

    @GetMapping("/documents/{id}")
    ResponseEntity<FinancialDocuments.Detail> document(@AuthenticationPrincipal SessionPrincipal principal,
            @PathVariable UUID id) {
        return detail(documents.get(principal.userId(), id));
    }

    @PatchMapping("/documents/{id}/extraction")
    ResponseEntity<FinancialDocuments.Detail> correct(@AuthenticationPrincipal SessionPrincipal principal, @PathVariable UUID id,
            @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String version,
            @Valid @RequestBody FinancialDocuments.Correction correction) {
        return detail(documents.correct(principal, id, revision(version), correction));
    }

    @DeleteMapping("/documents/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@AuthenticationPrincipal SessionPrincipal principal, @PathVariable UUID id,
                @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String version) {
        documents.delete(principal, id, revision(version));
    }

    private static ResponseEntity<FinancialDocuments.Detail> detail(FinancialDocuments.Detail value) {
        return ResponseEntity.ok().eTag(tag(value.metadata().revision())).body(value);
    }

    private static String tag(long value) {
        return "\"" + value + "\"";
    }

    private static long revision(String value) {
        if (value == null || !value.matches("\"[0-9]{1,18}\"")) {
            throw new ApiFailure(HttpStatus.PRECONDITION_REQUIRED, "REVISION_REQUIRED", "Send the latest record ETag.");
        }
        return Long.parseLong(value.substring(1, value.length() - 1));
    }

    record ErrorReport(UUID importId, String fileErrorCode, String fileError, List<ErrorRow> rows) {}
    record ErrorRow(int number, String status, String issueCode, String issue) {}
}
