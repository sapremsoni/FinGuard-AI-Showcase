package com.finguard.analytics;

import com.finguard.common.ApiFailure;
import com.finguard.common.ApiProblems;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

@RestControllerAdvice(assignableTypes = AnalyticsController.class)
class AnalyticsErrors {
    @ExceptionHandler(ApiFailure.class)
    ProblemDetail rejected(ApiFailure failure, HttpServletRequest req, HttpServletResponse res) {
        return ApiProblems.create(req, res, failure.status, failure.code, failure.getMessage());
    }

    @ExceptionHandler({MethodArgumentTypeMismatchException.class, MissingServletRequestParameterException.class})
    ProblemDetail invalid(HttpServletRequest req, HttpServletResponse res) {
        return ApiProblems.create(req, res, HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "Check the dashboard filters.");
    }

    @ExceptionHandler({DataAccessException.class, CannotCreateTransactionException.class})
    ProblemDetail unavailable(HttpServletRequest req, HttpServletResponse res) {
        return ApiProblems.create(req, res, HttpStatus.SERVICE_UNAVAILABLE, "DEPENDENCY_UNAVAILABLE",
            "Unable to load analytics. Try again.");
    }
}
