package com.finguard.admin;

import java.util.UUID;

import com.fasterxml.jackson.databind.JsonNode;
import com.finguard.common.ApiFailure;
import com.finguard.common.ApiProblems;
import com.finguard.health.HealthController;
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
@RequestMapping("/api/v1/admin")
class AdminController {
    record StatusInput(boolean suspended, String reason) {}
    record Health(String application, String database, String ml) {}
    private final Administration admin;
    private final HealthController health;

    AdminController(Administration admin, HealthController health) {
        this.admin = admin;
        this.health = health;
    }

    @GetMapping("/health")
    Health health(HttpServletRequest request, HttpServletResponse response) {
        String trace = ApiProblems.correlationId(request);
        response.setHeader("X-Correlation-ID", trace);
        var result = health.snapshot(trace);
        return new Health("live", result.database(), result.ml());
    }

    @GetMapping("/statistics")
    Administration.Statistics statistics() {
        return admin.statistics();
    }

    @GetMapping("/users")
    Administration.Page<Administration.User> users(@RequestParam(required = false) UUID cursor,
                                                    @RequestParam(required = false) UUID id,
                                                    @RequestParam(defaultValue = "25") int limit) {
        return admin.users(cursor, id, limit(limit));
    }

    @GetMapping("/audit")
    Administration.Page<Administration.Audit> audit(@RequestParam(required = false) Long cursor,
                                                    @RequestParam(defaultValue = "25") int limit) {
        if (cursor != null && cursor < 1) throw invalid("Choose a valid audit cursor.");
        return admin.audit(cursor, limit(limit));
    }

    @PatchMapping("/users/{id}/status")
    Administration.User status(@AuthenticationPrincipal SessionPrincipal actor, @PathVariable UUID id,
            @io.swagger.v3.oas.annotations.parameters.RequestBody(
                content = @io.swagger.v3.oas.annotations.media.Content(schema =
                    @io.swagger.v3.oas.annotations.media.Schema(implementation = StatusInput.class)))
            @RequestBody JsonNode input, HttpServletRequest request, HttpServletResponse response) {
        var reason = input.path("reason");
        var suspended = input.path("suspended");
        if (!input.isObject() || input.size() != 2 || !suspended.isBoolean() || !reason.isTextual()) {
            throw invalid("Provide a status and a reason.");
        }
        String text = reason.textValue().strip();
        if (text.isBlank() || text.length() > 300 || text.codePoints().anyMatch(Character::isISOControl)) {
            throw invalid("Enter a reason from 1 to 300 characters without control characters.");
        }
        String trace = ApiProblems.correlationId(request);
        response.setHeader("X-Correlation-ID", trace);
        return admin.status(actor, id, suspended.booleanValue(), text, trace);
    }

    private static int limit(int limit) {
        if (limit < 1 || limit > 100) throw invalid("Choose a page size from 1 to 100.");
        return limit;
    }

    private static ApiFailure invalid(String message) {
        return new ApiFailure(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", message);
    }

    @ExceptionHandler(ApiFailure.class)
    ProblemDetail failure(ApiFailure error, HttpServletRequest request, HttpServletResponse response) {
        return ApiProblems.create(request, response, error.status, error.code, error.getMessage());
    }

    @ExceptionHandler({MethodArgumentTypeMismatchException.class, HttpMessageNotReadableException.class})
    ProblemDetail invalid(HttpServletRequest request, HttpServletResponse response) {
        return failure(invalid("Check the administration request."), request, response);
    }

    @ExceptionHandler(DataAccessException.class)
    ProblemDetail unavailable(HttpServletRequest request, HttpServletResponse response) {
        return failure(new ApiFailure(HttpStatus.SERVICE_UNAVAILABLE, "DEPENDENCY_UNAVAILABLE",
            "Administration storage is temporarily unavailable."), request, response);
    }
}
