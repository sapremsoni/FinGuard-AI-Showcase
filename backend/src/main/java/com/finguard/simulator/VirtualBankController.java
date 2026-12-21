package com.finguard.simulator;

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
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/virtual")
class VirtualBankController {
    private final VirtualBank bank;

    VirtualBankController(VirtualBank bank) {
        this.bank = bank;
    }

    @GetMapping
    VirtualBank.Overview overview(@AuthenticationPrincipal SessionPrincipal user, @RequestParam(defaultValue = "0") int page) {
        return bank.overview(user.userId(), page);
    }

    @PostMapping("/accounts")
    @ResponseStatus(HttpStatus.CREATED)
    VirtualBank.Account create(@AuthenticationPrincipal SessionPrincipal user, @Valid @RequestBody VirtualBank.NewAccount input) {
        return bank.create(user, input);
    }

    @PostMapping("/transactions")
    VirtualBank.Operation post(@AuthenticationPrincipal SessionPrincipal user,
                               @RequestHeader("Idempotency-Key") UUID key, @Valid @RequestBody VirtualBank.Payment input) {
        return bank.post(user, key, input);
    }

    @ExceptionHandler(ApiFailure.class)
    ProblemDetail failure(ApiFailure error, HttpServletRequest req, HttpServletResponse res) {
        return ApiProblems.create(req, res, error.status, error.code, error.getMessage());
    }

    @ExceptionHandler({MethodArgumentTypeMismatchException.class, MethodArgumentNotValidException.class,
        HttpMessageNotReadableException.class, MissingRequestHeaderException.class})
    ProblemDetail requestError(HttpServletRequest req, HttpServletResponse res) {
        return ApiProblems.create(req, res, HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "Check the simulation values and request key.");
    }

    @ExceptionHandler(DataAccessException.class)
    ProblemDetail storageError(HttpServletRequest req, HttpServletResponse res) {
        return ApiProblems.create(req, res, HttpStatus.SERVICE_UNAVAILABLE, "DEPENDENCY_UNAVAILABLE",
            "Simulation data is temporarily unavailable.");
    }
}
