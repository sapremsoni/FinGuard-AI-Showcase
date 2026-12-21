package com.finguard.finance;

import com.finguard.common.ApiFailure;
import org.springframework.http.HttpStatus;

final class LedgerFailure extends ApiFailure {
    LedgerFailure(HttpStatus status, String code, String detail) {
        super(status, code, detail);
    }

    static LedgerFailure invalid(String detail) {
        return new LedgerFailure(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", detail);
    }

    static LedgerFailure missing() {
        return new LedgerFailure(HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND", "Financial record not found.");
    }

    static LedgerFailure conflict(String code, String detail) {
        return new LedgerFailure(HttpStatus.CONFLICT, code, detail);
    }

    static LedgerFailure stale() {
        return new LedgerFailure(HttpStatus.PRECONDITION_FAILED, "REVISION_MISMATCH", "Reload the record before updating it.");
    }
}
