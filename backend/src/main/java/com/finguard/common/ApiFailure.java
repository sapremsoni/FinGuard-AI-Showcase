package com.finguard.common;

import org.springframework.http.HttpStatus;

public class ApiFailure extends RuntimeException {
    public final HttpStatus status;
    public final String code;

    public ApiFailure(HttpStatus status, String code, String detail) {
        super(detail);
        this.status = status;
        this.code = code;
    }
}
