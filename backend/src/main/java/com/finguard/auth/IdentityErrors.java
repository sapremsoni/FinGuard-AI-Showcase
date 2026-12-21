package com.finguard.auth;

import com.finguard.common.ApiProblems;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

@RestControllerAdvice(assignableTypes = IdentityController.class)
class IdentityErrors {
    @ExceptionHandler(AuthFailure.class)
    ProblemDetail rejected(AuthFailure failure, HttpServletRequest req, HttpServletResponse res) {
        return ApiProblems.create(req, res, failure.status, failure.code, failure.getMessage());
    }

    @ExceptionHandler(AuthLimits.RateLimited.class)
    ProblemDetail limited(AuthLimits.RateLimited limit, HttpServletRequest req, HttpServletResponse res) {
        res.setHeader("Retry-After", Integer.toString(limit.retryAfter));
        return ApiProblems.create(req, res, HttpStatus.TOO_MANY_REQUESTS, "RATE_LIMITED", "Try again later.");
    }

    @ExceptionHandler({MethodArgumentNotValidException.class, HttpMessageNotReadableException.class,
        MethodArgumentTypeMismatchException.class})
    ProblemDetail invalid(HttpServletRequest req, HttpServletResponse res) {
        return ApiProblems.create(req, res, HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "Check the submitted fields.");
    }

    @ExceptionHandler(DataAccessException.class)
    ProblemDetail unavailable(HttpServletRequest req, HttpServletResponse res) {
        return ApiProblems.create(req, res, HttpStatus.SERVICE_UNAVAILABLE, "DEPENDENCY_UNAVAILABLE",
            "Identity storage is unavailable.");
    }
}
