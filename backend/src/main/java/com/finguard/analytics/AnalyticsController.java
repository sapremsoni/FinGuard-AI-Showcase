package com.finguard.analytics;

import java.time.LocalDate;
import java.util.UUID;

import com.finguard.security.SessionPrincipal;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import static com.finguard.analytics.AnalyticsModels.*;

@RestController
@RequestMapping("/api/v1/analytics")
class AnalyticsController {
    private final AnalyticsService service;

    AnalyticsController(AnalyticsService service) {
        this.service = service;
    }

    @GetMapping
    Dashboard dashboard(@AuthenticationPrincipal SessionPrincipal principal,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) UUID accountId, @RequestParam(required = false) String currency) {
        return service.dashboard(principal.userId(), AnalyticsWindow.of(from, to), accountId, currency);
    }

    @GetMapping("/summary")
    SummaryResult summary(@AuthenticationPrincipal SessionPrincipal principal,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) UUID accountId, @RequestParam(required = false) String currency) {
        return service.summary(principal.userId(), AnalyticsWindow.of(from, to), accountId, currency);
    }

    @GetMapping("/trends")
    TrendResult trends(@AuthenticationPrincipal SessionPrincipal principal,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) UUID accountId, @RequestParam(required = false) String currency) {
        return service.trends(principal.userId(), AnalyticsWindow.of(from, to), accountId, currency);
    }

    @GetMapping("/breakdown")
    BreakdownResult breakdown(@AuthenticationPrincipal SessionPrincipal principal,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) UUID accountId, @RequestParam(required = false) String currency,
            @RequestParam(defaultValue = "CATEGORY") Grouping group) {
        return service.breakdown(principal.userId(), AnalyticsWindow.of(from, to), accountId, currency, group);
    }
}
