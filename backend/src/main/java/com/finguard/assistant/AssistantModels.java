package com.finguard.assistant;

import java.io.IOException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.JsonDeserializer;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

final class AssistantModels {
    private AssistantModels() {}

    enum Intent { SPENDING, CATEGORY_CHANGES, BUDGETS, SAVINGS, SUBSCRIPTIONS, FRAUD_ALERTS, FORECASTS }
    enum Ledger {
        FINANCIAL, SIMULATOR;

        @JsonCreator
        static Ledger parse(JsonNode input) {
            if (!input.isTextual()) throw new IllegalArgumentException("Ledger must be a string.");
            return valueOf(input.textValue());
        }
    }
    enum Status { ANSWERED, INSUFFICIENT_DATA, UNSUPPORTED }
    record Create(@NotBlank @Size(max = 100) @JsonDeserialize(using = Text.class) String title) {}
    record Ask(@NotBlank @Size(max = 500) @JsonDeserialize(using = Text.class) String question, LocalDate from, LocalDate to,
               @Pattern(regexp = "[A-Z]{3}") @JsonDeserialize(using = Text.class) String currency, Ledger ledger) {}
    static final class Text extends JsonDeserializer<String> {
        @Override
        public String deserialize(JsonParser parser, DeserializationContext context) throws IOException {
            if (!parser.hasToken(JsonToken.VALUE_STRING)) {
                return context.reportInputMismatch(String.class, "Expected a JSON string");
            }
            return parser.getText();
        }
    }

    record Conversation(UUID id, String title, OffsetDateTime createdAt) {}
    record Message(UUID id, String question, Answer answer, OffsetDateTime createdAt) {}
    record Page<T>(List<T> items, String nextCursor) {}
    record Source(String name, Ledger ledger, String currency, LocalDate from, LocalDate to,
                  LocalDate previousFrom, LocalDate asOf) {}
    record Fact(String label, String value) {}
    record Answer(Intent intent, Status status, String summary, Source source, List<Fact> facts,
                  String interpretation) {
        Answer interpreted(String text) {
            return new Answer(intent, status, summary, source, facts, text);
        }
    }
}
