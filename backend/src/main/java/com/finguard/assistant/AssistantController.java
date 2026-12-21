package com.finguard.assistant;

import java.util.UUID;

import com.finguard.common.ApiFailure;
import com.finguard.common.ApiProblems;
import com.finguard.security.SessionPrincipal;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import static com.finguard.assistant.AssistantModels.*;

@RestController
@RequestMapping("/api/v1/assistant/conversations")
class AssistantController {
    private final AssistantHistory history;
    private final AssistantFacts facts;
    private final AssistantInterpretation interpretation;

    AssistantController(AssistantHistory history, AssistantFacts facts, AssistantInterpretation interpretation) {
        this.history = history;
        this.facts = facts;
        this.interpretation = interpretation;
    }

    @GetMapping
    Page<Conversation> list(@AuthenticationPrincipal SessionPrincipal user, @RequestParam(required = false) String cursor,
                            @RequestParam(defaultValue = "25") int limit) {
        return history.conversations(user.userId(), cursor, limit(limit));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    Conversation create(@AuthenticationPrincipal SessionPrincipal user, @Valid @RequestBody Create input) {
        return history.create(user.userId(), input.title());
    }

    @GetMapping("/{id}/messages")
    Page<Message> messages(@AuthenticationPrincipal SessionPrincipal user, @PathVariable UUID id,
                           @RequestParam(required = false) String cursor, @RequestParam(defaultValue = "25") int limit) {
        return history.messages(user.userId(), id, cursor, limit(limit));
    }

    @PostMapping("/{id}/messages")
    @ResponseStatus(HttpStatus.CREATED)
    Message ask(@AuthenticationPrincipal SessionPrincipal user, @PathVariable UUID id, @Valid @RequestBody Ask input) {
        history.require(user.userId(), id, false);
        var answer = facts.answer(user.userId(), input);
        return history.save(user.userId(), id, input.question(), interpretation.interpret(answer));
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@AuthenticationPrincipal SessionPrincipal user, @PathVariable UUID id) {
        history.delete(user.userId(), id);
    }

    private static int limit(int limit) {
        if (limit < 1 || limit > 100) throw invalid("Choose a page size from 1 to 100.");
        return limit;
    }

    static ApiFailure invalid(String message) {
        return new ApiFailure(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", message);
    }

    @ExceptionHandler(ApiFailure.class)
    ProblemDetail failure(ApiFailure error, HttpServletRequest request, HttpServletResponse response) {
        return ApiProblems.create(request, response, error.status, error.code, error.getMessage());
    }

    @ExceptionHandler({MethodArgumentNotValidException.class, MethodArgumentTypeMismatchException.class,
        HttpMessageNotReadableException.class})
    ProblemDetail invalidRequest(HttpServletRequest request, HttpServletResponse response) {
        return failure(invalid("Check the conversation, question and filters."), request, response);
    }

    @ExceptionHandler(DataAccessException.class)
    ProblemDetail unavailable(HttpServletRequest request, HttpServletResponse response) {
        return failure(new ApiFailure(HttpStatus.SERVICE_UNAVAILABLE, "DEPENDENCY_UNAVAILABLE",
            "Assistant data is temporarily unavailable."), request, response);
    }
}
