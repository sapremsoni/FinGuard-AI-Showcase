package com.finguard.document;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Set;

import com.finguard.common.ApiFailure;
import org.springframework.http.HttpStatus;
import org.springframework.web.multipart.MultipartFile;

record UploadFile(String name, Kind kind, byte[] bytes, String sha256) {
    static final int MAX_BYTES = 2 * 1024 * 1024;
    private static final Set<String> PDF_CONTENT = Set.of("application/pdf", "application/octet-stream");
    private static final Set<String> CSV_CONTENT = Set.of("text/csv", "application/csv", "text/plain",
        "application/vnd.ms-excel", "application/octet-stream");

    enum Kind { CSV, PDF }

    static UploadFile load(MultipartFile file, boolean pdfOnly) {
        String name = file.getOriginalFilename();
        if (name == null || name.isBlank() || name.length() > 120 || name.matches("(?s).*[\\\\/\\p{Cntrl}].*")) {
            throw new ApiFailure(HttpStatus.BAD_REQUEST, "INVALID_FILENAME", "Use a file name of up to 120 characters.");
        }
        String lower = name.toLowerCase(Locale.ROOT);
        Kind kind = lower.endsWith(".pdf") ? Kind.PDF : lower.endsWith(".csv") ? Kind.CSV : null;
        String media = file.getContentType() == null ? "application/octet-stream"
            : file.getContentType().split(";", 2)[0].trim().toLowerCase(Locale.ROOT);
        if (kind == null || pdfOnly && kind != Kind.PDF ||
                kind == Kind.PDF && !PDF_CONTENT.contains(media) || kind == Kind.CSV && !CSV_CONTENT.contains(media)) {
            throw new ApiFailure(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "UNSUPPORTED_FILE",
                pdfOnly ? "Choose a text PDF." : "Choose a CSV statement or a text PDF.");
        }
        if (file.isEmpty()) throw new ApiFailure(HttpStatus.BAD_REQUEST, "EMPTY_FILE", "Choose a file with content.");
        if (file.getSize() > MAX_BYTES) throw tooLarge();
        try (var stream = file.getInputStream()) {
            byte[] value = stream.readNBytes(MAX_BYTES + 1);
            if (value.length > MAX_BYTES) throw tooLarge();
            boolean pdfSignature = value.length >= 5 && new String(value, 0, 5, StandardCharsets.US_ASCII).equals("%PDF-");
            if (kind == Kind.PDF && !pdfSignature || kind == Kind.CSV && pdfSignature) {
                throw new ApiFailure(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "FILE_SIGNATURE_MISMATCH",
                    "The file content does not match its extension.");
            }
            return new UploadFile(name, kind, value, digest(value));
        } catch (IOException error) {
            throw new ApiFailure(HttpStatus.BAD_REQUEST, "UNREADABLE_FILE", "The uploaded file could not be read.");
        }
    }

    static ApiFailure tooLarge() {
        return new ApiFailure(HttpStatus.PAYLOAD_TOO_LARGE, "FILE_TOO_LARGE", "Upload a file of 2 MiB or smaller.");
    }

    static String digest(byte[] value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value));
        } catch (NoSuchAlgorithmException unavailable) {
            throw new IllegalStateException("SHA-256 is unavailable", unavailable);
        }
    }
}
