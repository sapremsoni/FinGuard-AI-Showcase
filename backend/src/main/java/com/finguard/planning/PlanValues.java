package com.finguard.planning;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import com.finguard.common.ApiFailure;
import com.finguard.finance.Money;
import org.springframework.http.HttpStatus;

final class PlanValues {
    private PlanValues() {}

    static ApiFailure invalid(String message) {
        return new ApiFailure(HttpStatus.BAD_REQUEST, "INVALID_PLAN", message);
    }

    static ApiFailure missing() {
        return new ApiFailure(HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND", "Planning record not found.");
    }

    static ApiFailure conflict(String message) {
        return new ApiFailure(HttpStatus.CONFLICT, "PLAN_CONFLICT", message);
    }

    static void revision(long actual, long expected) {
        if (actual != expected) {
            throw new ApiFailure(HttpStatus.PRECONDITION_FAILED, "REVISION_MISMATCH", "Reload this record before editing.");
        }
    }

    static BigDecimal amount(String value, String currency) {
        return Money.parse(value, currency, true);
    }

    static LocalDate month(String value) {
        try {
            LocalDate date = YearMonth.parse(value).atDay(1);
            if (date.getYear() >= 2 && date.getYear() <= 9998) return date;
        } catch (java.time.DateTimeException invalid) {
            throw invalid("Choose a month in YYYY-MM format.");
        }
        throw invalid("Choose a supported calendar month.");
    }

    static String percent(BigDecimal numerator, BigDecimal denominator) {
        return numerator.movePointRight(2).divide(denominator, 1, RoundingMode.HALF_UP).toPlainString();
    }

    static String money(BigDecimal value, String currency) {
        return Money.format(value, currency);
    }
}
