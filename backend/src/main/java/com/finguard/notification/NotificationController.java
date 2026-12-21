package com.finguard.notification;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.fasterxml.jackson.databind.JsonNode;
import com.finguard.common.ApiFailure;
import com.finguard.common.ApiProblems;
import com.finguard.security.SessionPrincipal;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@RestController
@RequestMapping("/api/v1")
class NotificationController {
    record ReadInput(boolean read) {}
    record PreferenceInput(NotificationInbox.Kind kind, boolean enabled) {}

    private final NotificationInbox inbox;
    private final NotificationStream streams;

    NotificationController(NotificationInbox inbox, NotificationStream streams) {
        this.inbox = inbox;
        this.streams = streams;
    }

    @GetMapping("/notifications")
    NotificationInbox.Page list(@AuthenticationPrincipal SessionPrincipal user,
            @RequestParam(defaultValue = "false") boolean unread, @RequestParam(required = false) String cursor,
            @RequestParam(defaultValue = "25") int limit) {
        if (limit < 1 || limit > 100) throw invalid("Choose a page size from 1 to 100.");
        return inbox.list(user.userId(), unread, sequence(cursor), limit);
    }

    @PatchMapping("/notifications/{id}")
    NotificationInbox.Item read(@AuthenticationPrincipal SessionPrincipal user, @PathVariable UUID id,
            @io.swagger.v3.oas.annotations.parameters.RequestBody(
                content = @io.swagger.v3.oas.annotations.media.Content(schema =
                    @io.swagger.v3.oas.annotations.media.Schema(implementation = ReadInput.class)))
            @RequestBody JsonNode body) {
        return inbox.read(user.userId(), id, booleanField(body, "read", 1));
    }

    @GetMapping("/notification-preferences")
    Map<String, List<NotificationInbox.Preference>> preferences(@AuthenticationPrincipal SessionPrincipal user) {
        return Map.of("items", inbox.preferences(user.userId()));
    }

    @PatchMapping("/notification-preferences")
    NotificationInbox.Preference preference(@AuthenticationPrincipal SessionPrincipal user,
            @io.swagger.v3.oas.annotations.parameters.RequestBody(
                content = @io.swagger.v3.oas.annotations.media.Content(schema =
                    @io.swagger.v3.oas.annotations.media.Schema(implementation = PreferenceInput.class)))
            @RequestBody JsonNode body) {
        boolean enabled = booleanField(body, "enabled", 2);
        NotificationInbox.Kind kind;
        try {
            kind = NotificationInbox.Kind.valueOf(body.path("kind").asText());
        } catch (IllegalArgumentException invalid) {
            throw invalid("Choose a supported notification kind.");
        }
        return inbox.preference(user.userId(), kind, enabled);
    }

    @GetMapping(path = "/notifications/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    SseEmitter stream(@AuthenticationPrincipal SessionPrincipal user,
            @RequestHeader(name = "Last-Event-ID", required = false) String lastEventId, HttpServletResponse response) {
        var cursor = sequence(lastEventId);
        response.setHeader("Cache-Control", "no-store");
        response.setHeader("X-Accel-Buffering", "no");
        return streams.connect(user, cursor);
    }

    static Long sequence(String raw) {
        if (raw == null) return null;
        if (!raw.matches("0|[1-9][0-9]{0,18}")) throw invalid("Invalid notification cursor.");
        try {
            return Long.parseLong(raw);
        } catch (NumberFormatException invalid) {
            throw invalid("Invalid notification cursor.");
        }
    }

    private static boolean booleanField(JsonNode body, String field, int size) {
        if (!body.isObject() || body.size() != size || !body.path(field).isBoolean()) {
            throw invalid("Provide the expected notification fields.");
        }
        return body.path(field).booleanValue();
    }

    private static ApiFailure invalid(String message) {
        return new ApiFailure(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", message);
    }

    @ExceptionHandler(ApiFailure.class)
    ProblemDetail failure(ApiFailure error, HttpServletRequest request, HttpServletResponse response) {
        if (error.status == HttpStatus.TOO_MANY_REQUESTS) response.setHeader("Retry-After", "3");
        return ApiProblems.create(request, response, error.status, error.code, error.getMessage());
    }

    @ExceptionHandler({MethodArgumentTypeMismatchException.class, HttpMessageNotReadableException.class})
    ProblemDetail invalid(HttpServletRequest request, HttpServletResponse response) {
        return failure(invalid("Check the notification request."), request, response);
    }

    @ExceptionHandler(DataAccessException.class)
    ProblemDetail unavailable(HttpServletRequest request, HttpServletResponse response) {
        return failure(new ApiFailure(HttpStatus.SERVICE_UNAVAILABLE, "DEPENDENCY_UNAVAILABLE",
            "Notifications are temporarily unavailable."), request, response);
    }
}
