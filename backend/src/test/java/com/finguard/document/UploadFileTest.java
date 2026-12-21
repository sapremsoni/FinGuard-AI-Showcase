package com.finguard.document;

import java.nio.charset.StandardCharsets;

import com.finguard.common.ApiFailure;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

import static org.junit.jupiter.api.Assertions.*;

class UploadFileTest {
    @Test
    void validatesMediaAndSignaturesWithoutRelyingOnTheFileName() {
        var incorrect = new MockMultipartFile("file", "example.pdf", "application/pdf", "not pdf".getBytes(StandardCharsets.UTF_8));
        assertEquals("FILE_SIGNATURE_MISMATCH", assertThrows(ApiFailure.class, () -> UploadFile.load(incorrect, false)).code);
        var mismatch = new MockMultipartFile("file", "example.csv", "text/csv", "%PDF-1.4".getBytes(StandardCharsets.UTF_8));
        assertEquals("FILE_SIGNATURE_MISMATCH", assertThrows(ApiFailure.class, () -> UploadFile.load(mismatch, false)).code);
    }

    @Test
    void rejectsPathComponentsAndOversizeBeforePassingBytesToTheParser() {
        var path = new MockMultipartFile("file", "../example.csv", "text/csv", "plain".getBytes(StandardCharsets.UTF_8));
        assertEquals("INVALID_FILENAME", assertThrows(ApiFailure.class, () -> UploadFile.load(path, false)).code);
        var oversized = new MockMultipartFile("file", "large.csv", "text/csv", new byte[UploadFile.MAX_BYTES + 1]);
        assertEquals("FILE_TOO_LARGE", assertThrows(ApiFailure.class, () -> UploadFile.load(oversized, false)).code);
    }

    @Test
    void hashesRawBytesIndependentlyFromTheDisplayName() {
        byte[] csv = "Date,Description,Amount\n2025-03-01,Sample,1.00".getBytes(StandardCharsets.UTF_8);
        var one = UploadFile.load(new MockMultipartFile("file", "example.csv", "text/csv", csv), false);
        var two = UploadFile.load(new MockMultipartFile("file", "renamed.csv", "application/octet-stream", csv), false);
        assertEquals(one.sha256(), two.sha256());
        assertEquals("renamed.csv", two.name());
        assertEquals(UploadFile.Kind.CSV, two.kind());
    }
}
