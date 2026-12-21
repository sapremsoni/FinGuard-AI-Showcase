package com.finguard.document;

import java.util.Map;

final class ParseMessages {
    private static final Map<String, String> MESSAGES = Map.ofEntries(
        Map.entry("INVALID_CSV", "The CSV could not be read as a valid UTF-8 CSV."),
        Map.entry("INVALID_PDF", "The PDF could not be read."),
        Map.entry("ENCRYPTED_PDF", "Upload an unlocked copy of the PDF."),
        Map.entry("ACTIVE_PDF", "Upload a static PDF without interactive forms, annotations, or embedded files."),
        Map.entry("SCANNED_PDF", "A text layer is required. Use a text PDF or an exported CSV."),
        Map.entry("UNSUPPORTED_LAYOUT", "Choose a supported statement layout and check its headers."),
        Map.entry("AMBIGUOUS_LAYOUT", "Choose one statement layout and remove ambiguous amount columns."),
        Map.entry("NO_ROWS", "The statement has a header but no transaction rows."),
        Map.entry("ROW_LIMIT", "Split the statement into files with at most 500 transaction rows."),
        Map.entry("PAGE_LIMIT", "Split the PDF into files with at most 30 pages."),
        Map.entry("TEXT_LIMIT", "The extracted text exceeds the 100,000-character limit."),
        Map.entry("PARSE_LIMIT", "The file exceeded the safe processing limits or could not be parsed."),
        Map.entry("FILE_SIZE", "Choose a nonempty file of 2 MiB or smaller."),
        Map.entry("COLUMN_COUNT", "The number of values differs from the header."),
        Map.entry("INVALID_DATE", "Use a valid ISO or day-first date."),
        Map.entry("INVALID_AMOUNT", "Use a valid amount for the account currency and one debit or credit per row."),
        Map.entry("INVALID_DESCRIPTION", "Supply a description of up to 160 characters."),
        Map.entry("INVALID_REFERENCE", "Use at most 120 characters for the reference."),
        Map.entry("INVALID_CURRENCY", "Use a three-letter currency code."),
        Map.entry("CURRENCY_MISMATCH", "The row currency differs from the selected account."),
        Map.entry("BEFORE_ACCOUNT_OPENING", "The posting date precedes the account opening date."),
        Map.entry("MATCHING_ENTRY", "A matching transaction already exists or appears earlier in this file."),
        Map.entry("NOT_SELECTED", "The row was left out of confirmation.")
    );

    private ParseMessages() {}

    static String known(String code) {
        return code != null && MESSAGES.containsKey(code) ? code : "PARSE_LIMIT";
    }

    static String detail(String code) {
        return code == null ? null : MESSAGES.get(known(code));
    }
}
