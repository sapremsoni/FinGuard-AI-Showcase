package com.finguard.forecast;

import java.util.UUID;

import com.finguard.common.ApiFailure;
import com.finguard.common.ApiProblems;
import com.finguard.security.SessionPrincipal;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

@RestController
@RequestMapping("/api/v1/forecasts")
class ForecastController {
    private final ForecastRuns runs;

    ForecastController(ForecastRuns runs) {
        this.runs = runs;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.ACCEPTED)
    ForecastRuns.Summary enqueue(@AuthenticationPrincipal SessionPrincipal principal,
                                 @RequestBody ForecastRuns.Input input) {
        return runs.enqueue(principal, input);
    }

    @GetMapping
    ForecastRuns.History list(@AuthenticationPrincipal SessionPrincipal principal,
                             @RequestParam(defaultValue = "0") int page) {
        return runs.list(principal.userId(), page);
    }

    @GetMapping("/{id}")
    ForecastRuns.Detail detail(@AuthenticationPrincipal SessionPrincipal principal, @PathVariable UUID id) {
        return runs.detail(principal.userId(), id);
    }

    @ExceptionHandler(ApiFailure.class)
    ProblemDetail failure(ApiFailure error, HttpServletRequest request, HttpServletResponse response) {
        return ApiProblems.create(request, response, error.status, error.code, error.getMessage());
    }

    @ExceptionHandler({HttpMessageNotReadableException.class, MethodArgumentTypeMismatchException.class})
    ProblemDetail invalid(HttpServletRequest request, HttpServletResponse response) {
        return failure(ForecastRuns.invalid("Provide a valid target, currency, cutoff, horizon or forecast identifier."),
            request, response);
    }

    @ExceptionHandler(DataAccessException.class)
    ProblemDetail unavailable(HttpServletRequest request, HttpServletResponse response) {
        return ApiProblems.create(request, response, HttpStatus.SERVICE_UNAVAILABLE,
            "DEPENDENCY_UNAVAILABLE", "Forecast storage is temporarily unavailable.");
    }
}
