package com.finguard.document;

import com.finguard.auth.AuthLimits;
import com.finguard.common.ApiFailure;
import com.finguard.common.ApiProblems;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;

@RestControllerAdvice(assignableTypes = DocumentController.class)
class DocumentErrors {
    @ExceptionHandler(ApiFailure.class)
    ProblemDetail rejected(ApiFailure failure, HttpServletRequest req, HttpServletResponse res) {
        return ApiProblems.create(req, res, failure.status, failure.code, failure.getMessage());
    }

    @ExceptionHandler(AuthLimits.RateLimited.class)
    ProblemDetail limited(AuthLimits.RateLimited limit, HttpServletRequest req, HttpServletResponse res) {
        res.setHeader("Retry-After", Integer.toString(limit.retryAfter));
        return ApiProblems.create(req, res, HttpStatus.TOO_MANY_REQUESTS, "RATE_LIMITED", "Try uploading again later.");
    }

    @ExceptionHandler({MethodArgumentNotValidException.class, HttpMessageNotReadableException.class,
        MethodArgumentTypeMismatchException.class, MissingServletRequestParameterException.class})
    ProblemDetail invalid(HttpServletRequest req, HttpServletResponse res) {
        return ApiProblems.create(req, res, HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "Check the submitted fields.");
    }

    @ExceptionHandler(DataAccessException.class)
    ProblemDetail unavailable(HttpServletRequest req, HttpServletResponse res) {
        return ApiProblems.create(req, res, HttpStatus.SERVICE_UNAVAILABLE, "DEPENDENCY_UNAVAILABLE", "Document storage is unavailable.");
    }
}

@RestControllerAdvice
class MultipartErrors {
    @ExceptionHandler(MaxUploadSizeExceededException.class)
    ProblemDetail oversized(HttpServletRequest req, HttpServletResponse res) {
        var failure = UploadFile.tooLarge();
        return ApiProblems.create(req, res, failure.status, failure.code, failure.getMessage());
    }

    @ExceptionHandler(MultipartException.class)
    ProblemDetail malformed(HttpServletRequest req, HttpServletResponse res) {
        return ApiProblems.create(req, res, HttpStatus.BAD_REQUEST, "INVALID_UPLOAD", "Submit a valid multipart upload.");
    }
}
