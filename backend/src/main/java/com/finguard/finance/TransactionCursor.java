package com.finguard.finance;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.Base64;
import java.util.UUID;

import static com.finguard.finance.LedgerModels.Transaction;

final class TransactionCursor {
    private TransactionCursor() {}

    enum Sort {
        NEWEST("posted_on", "DESC", "<"),
        OLDEST("posted_on", "ASC", ">"),
        HIGHEST("amount", "DESC", "<"),
        LOWEST("amount", "ASC", ">");

        final String column;
        final String order;
        final String comparison;

        Sort(String column, String order, String comparison) {
            this.column = column;
            this.order = order;
            this.comparison = comparison;
        }

        static Sort from(String value) {
            return switch (value == null ? "newest" : value) {
                case "newest" -> NEWEST;
                case "oldest" -> OLDEST;
                case "highest" -> HIGHEST;
                case "lowest" -> LOWEST;
                default -> throw LedgerFailure.invalid("Choose a supported transaction sort.");
            };
        }

        boolean usesAmount() {
            return this == HIGHEST || this == LOWEST;
        }

        String value(Transaction row) {
            return usesAmount() ? row.amount() : row.postedOn().toString();
        }
    }

    record Anchor(Object value, UUID id) {}

    static String encode(String scope, Sort sort, Transaction row) {
        String value = scope + "|" + sort.value(row) + "|" + row.id();
        return Base64.getUrlEncoder().withoutPadding().encodeToString(value.getBytes(StandardCharsets.UTF_8));
    }

    static Anchor decode(String token, String scope, Sort sort) {
        if (token == null || token.length() > 220 || token.isBlank()) throw invalid();
        try {
            String[] fields = new String(Base64.getUrlDecoder().decode(token), StandardCharsets.UTF_8).split("\\|", -1);
            if (fields.length != 3 || !scope.equals(fields[0])) throw invalid();
            Object value = sort.usesAmount() ? new BigDecimal(fields[1]) : LocalDate.parse(fields[1]);
            if (value instanceof BigDecimal amount && (amount.signum() <= 0 || amount.scale() < 0 ||
                    amount.scale() > 4 || amount.precision() > 19)) {
                throw invalid();
            }
            if (value instanceof LocalDate date) LedgerAccounts.validDate(date);
            return new Anchor(value, UUID.fromString(fields[2]));
        } catch (IllegalArgumentException | java.time.DateTimeException malformed) {
            throw invalid();
        }
    }

    private static LedgerFailure invalid() {
        return LedgerFailure.invalid("The page cursor is invalid for these filters.");
    }
}
