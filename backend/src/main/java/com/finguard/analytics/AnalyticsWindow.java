package com.finguard.analytics;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;

import com.finguard.common.ApiFailure;
import org.springframework.http.HttpStatus;

public record AnalyticsWindow(LocalDate from, LocalDate to, LocalDate previousFrom) {
    public static AnalyticsWindow of(LocalDate from, LocalDate to) {
        long days = ChronoUnit.DAYS.between(from, to);
        if (from.getYear() < 1 || to.getYear() > 9999 || days < 1 || days > 366) {
            throw invalid();
        }
        LocalDate previousFrom = from.minusDays(days);
        if (previousFrom.getYear() < 1) throw invalid();
        return new AnalyticsWindow(from, to, previousFrom);
    }

    private static ApiFailure invalid() {
        return new ApiFailure(HttpStatus.BAD_REQUEST, "INVALID_DATE_RANGE",
            "Choose an end date after the start date and a range of at most 366 days.");
    }
}
