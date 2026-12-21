package com.finguard.common;

import java.util.UUID;
import java.util.regex.Pattern;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;

public final class ApiProblems {
    private static final Pattern CORRELATION = Pattern.compile("[A-Za-z0-9._-]{1,64}");

    private ApiProblems() {}

    public static ProblemDetail create(HttpServletRequest request, HttpServletResponse response,
                                 HttpStatus status, String code, String detail) {
        String correlation = correlationId(request);
        response.setHeader("X-Correlation-ID", correlation);
        response.setHeader("Cache-Control", "no-store");
        if (status == HttpStatus.UNAUTHORIZED) response.setHeader("WWW-Authenticate", "Bearer");
        var problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setProperty("code", code);
        problem.setProperty("traceId", correlation);
        return problem;
    }

    public static String correlationId(HttpServletRequest request) {
        String candidate = request.getHeader("X-Correlation-ID");
        return candidate != null && CORRELATION.matcher(candidate).matches() ? candidate : UUID.randomUUID().toString();
    }
}
