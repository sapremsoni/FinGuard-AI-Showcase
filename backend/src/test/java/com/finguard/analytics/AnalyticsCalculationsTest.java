package com.finguard.analytics;

import java.math.BigDecimal;
import java.time.LocalDate;

import com.finguard.common.ApiFailure;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class AnalyticsCalculationsTest {
    @Test
    void previousPeriodHasEqualDurationIncludingLeapDay() {
        var window = AnalyticsWindow.of(LocalDate.parse("2024-02-28"), LocalDate.parse("2024-03-02"));
        assertEquals(LocalDate.parse("2024-02-25"), window.previousFrom());
    }

    @Test
    void boundsEmptyAndExcessivePeriods() {
        var start = LocalDate.parse("2025-01-01");
        assertThrows(ApiFailure.class, () -> AnalyticsWindow.of(start, start));
        assertThrows(ApiFailure.class, () -> AnalyticsWindow.of(start, start.plusDays(367)));
        assertDoesNotThrow(() -> AnalyticsWindow.of(start, start.plusDays(366)));
    }

    @Test
    void handlesZeroDenominatorsAndKeepsSignedExactPercentages() {
        assertNull(AnalyticsMetrics.percentage(BigDecimal.ONE, BigDecimal.ZERO));
        assertEquals("-33.3", AnalyticsMetrics.percentage(new BigDecimal("-0.10"), new BigDecimal("0.30")));
        assertEquals("100.0", AnalyticsMetrics.percentage(new BigDecimal("999999999999999.99"),
            new BigDecimal("999999999999999.99")));
    }

    @Test
    void flowStateUsesNetCashFlowAndActivity() {
        assertEquals("NO_ACTIVITY", AnalyticsMetrics.flowState(0, BigDecimal.ZERO));
        assertEquals("BALANCED", AnalyticsMetrics.flowState(1, BigDecimal.ZERO));
        assertEquals("DEFICIT", AnalyticsMetrics.flowState(1, BigDecimal.ONE.negate()));
        assertEquals("SAVING", AnalyticsMetrics.flowState(1, BigDecimal.ONE));
    }
}
