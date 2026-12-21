package com.finguard.document;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import com.finguard.common.ApiFailure;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

@Component
class ParserClient {
    enum Profile { AUTO, SIGNED_AMOUNT, DEBIT_CREDIT, HDFC }
    enum DocumentKind { BANK_STATEMENT, CREDIT_CARD_STATEMENT, SALARY_SLIP, INVOICE, RECEIPT, LOAN, UNKNOWN }
    static final Set<String> FIELD_NAMES = Set.of("reference", "date", "total", "currency", "period");
    private static final Set<String> LAYOUTS = Set.of("SIGNED_AMOUNT", "DEBIT_CREDIT", "HDFC");

    private final RestClient client;

    ParserClient(@Value("${finguard.ml.url}") String url, @Value("${finguard.ml.token}") String token) {
        var http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(1)).build();
        var factory = new JdkClientHttpRequestFactory(http);
        factory.setReadTimeout(Duration.ofSeconds(8));
        client = RestClient.builder().baseUrl(url).requestFactory(factory)
            .defaultHeaders(headers -> headers.setBearerAuth(token)).build();
    }

    StatementResult statement(UploadFile file, Profile profile) {
        StatementResult result;
        try {
            result = client.post().uri(builder -> builder.path("/internal/v1/statements/parse")
                    .queryParam("format", file.kind().name()).queryParam("profile", profile.name()).build())
                .contentType(MediaType.APPLICATION_OCTET_STREAM).body(file.bytes())
                .retrieve().body(StatementResult.class);
        } catch (RestClientException unavailable) {
            throw unavailable();
        }
        if (result == null) throw unavailable();
        if (result.error() != null) return result;
        if (result.layout() == null || !LAYOUTS.contains(result.layout()) || result.rows() == null ||
                result.rows().isEmpty() || result.rows().size() > 500) throw unavailable();
        var numbers = new HashSet<Integer>();
        for (var row : result.rows()) {
            if (row == null || row.number() < 1 || !numbers.add(row.number())) throw unavailable();
        }
        return result;
    }

    DocumentResult document(UploadFile file) {
        DocumentResult result;
        try {
            result = client.post().uri("/internal/v1/documents/extract")
                .contentType(MediaType.APPLICATION_OCTET_STREAM).body(file.bytes())
                .retrieve().body(DocumentResult.class);
        } catch (RestClientException unavailable) {
            throw unavailable();
        }
        if (result == null) throw unavailable();
        if (result.error() != null) return result;
        if (result.kind() == null || !Set.of("HEADING_MATCH", "UNCLASSIFIED").contains(
                result.classificationEvidence() == null ? "" : result.classificationEvidence()) ||
                result.text() == null || result.text().isBlank() ||
                result.text().codePointCount(0, result.text().length()) > 100_000 ||
                result.fields() == null || result.fields().size() > FIELD_NAMES.size()) throw unavailable();
        var names = new HashSet<String>();
        for (var field : result.fields()) {
            if (field == null || field.name() == null || !FIELD_NAMES.contains(field.name()) ||
                    !names.add(field.name()) || field.value() == null || field.value().isBlank() ||
                    field.value().length() > 160 || !"EXPLICIT_LABEL".equals(field.evidence())) throw unavailable();
        }
        return result;
    }

    private static ApiFailure unavailable() {
        return new ApiFailure(HttpStatus.SERVICE_UNAVAILABLE, "PARSER_UNAVAILABLE", "The parser is unavailable. Try again.");
    }

    record StatementResult(String layout, List<ParsedRow> rows, String error) {}
    record ParsedRow(int number, String postedOn, String direction, String amount, String merchant,
                     String reference, String currency, String error) {}
    record DocumentResult(DocumentKind kind, String classificationEvidence, List<Field> fields, String text, String error) {}
    record Field(String name, String value, String evidence) {}
}
