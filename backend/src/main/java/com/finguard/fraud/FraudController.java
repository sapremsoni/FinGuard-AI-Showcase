package com.finguard.fraud;

import java.util.List;
import java.util.UUID;

import com.fasterxml.jackson.databind.JsonNode;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;

import com.finguard.common.ApiFailure;
import com.finguard.common.ApiProblems;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.dao.DataAccessException;
import com.finguard.security.SessionPrincipal;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/fraud")
class FraudController {
    private final FraudEvaluations evaluations;

    private final FraudReviews reviews;

    FraudController(FraudEvaluations evaluations, FraudReviews reviews) {
        this.evaluations = evaluations;
        this.reviews = reviews;
    }

    enum Ledger { LEDGER, SIMULATION }
    record FeedbackInput(long revision, FraudReviews.Verdict verdict) {}
    record Assessments(List<FraudEvaluations.Assessment> items, boolean hasMore) {}

    @GetMapping("/assessments")
    Assessments assessments(@AuthenticationPrincipal SessionPrincipal principal,
                            @RequestParam(defaultValue = "LEDGER") Ledger ledger,
                            @RequestParam(defaultValue = "0") int page) {
        var results = evaluations.list(principal.userId(), ledger == Ledger.SIMULATION, offset(page));
        return new Assessments(results.size() > 25 ? results.subList(0, 25) : results, results.size() > 25);
    }
    @GetMapping("/assessments/{id}/history")
    FraudReviews.History history(@AuthenticationPrincipal SessionPrincipal principal, @PathVariable UUID id,
                                 @RequestParam(defaultValue = "LEDGER") Ledger ledger,
                                 @RequestParam(defaultValue = "0") int page) {
        return reviews.history(principal.userId(), id, ledger == Ledger.SIMULATION, offset(page));
    }

    @PutMapping("/assessments/{id}/feedback")
    FraudReviews.Feedback feedback(@AuthenticationPrincipal SessionPrincipal principal, @PathVariable UUID id,
                                   @RequestParam(defaultValue = "LEDGER") Ledger ledger,
                                   @io.swagger.v3.oas.annotations.parameters.RequestBody(required = true,
                                       content = @Content(schema = @Schema(implementation = FeedbackInput.class)))
                                   @RequestBody JsonNode body) {
        var revision = body.path("revision");
        var verdict = body.path("verdict");
        if (!body.isObject() || body.size() != 2 || !revision.isIntegralNumber() || !revision.canConvertToLong()
                || revision.longValue() < 0 || !verdict.isTextual()) throw invalidFeedback();
        FraudReviews.Verdict choice;
        try {
            choice = FraudReviews.Verdict.valueOf(verdict.textValue());
        } catch (IllegalArgumentException invalid) {
            throw invalidFeedback();
        }
        return reviews.report(principal.userId(), id, ledger == Ledger.SIMULATION, revision.longValue(), choice);
    }

    private static ApiFailure invalidFeedback() {
        return new ApiFailure(HttpStatus.BAD_REQUEST, "INVALID_FEEDBACK", "Provide a revision and a supported feedback verdict.");
    }

    private int offset(int page) {
        if (page < 0 || page > Integer.MAX_VALUE / 25) {
            throw new ApiFailure(HttpStatus.BAD_REQUEST, "INVALID_PAGE", "Choose a valid assessment page.");
        }
        return page * 25;
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ProblemDetail invalidBody(HttpServletRequest request, HttpServletResponse response) {
        return failure(invalidFeedback(), request, response);
    }

    @ExceptionHandler(ApiFailure.class)
    ProblemDetail failure(ApiFailure error, HttpServletRequest request, HttpServletResponse response) {
        return ApiProblems.create(request, response, error.status, error.code, error.getMessage());
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    ProblemDetail invalidQuery(HttpServletRequest request, HttpServletResponse response) {
        return ApiProblems.create(request, response, HttpStatus.BAD_REQUEST, "INVALID_QUERY",
            "Choose a valid ledger and page.");
    }

    @ExceptionHandler(DataAccessException.class)
    ProblemDetail storageUnavailable(HttpServletRequest request, HttpServletResponse response) {
        return ApiProblems.create(request, response, HttpStatus.SERVICE_UNAVAILABLE, "DEPENDENCY_UNAVAILABLE",
            "Fraud assessments are temporarily unavailable.");
    }
}
