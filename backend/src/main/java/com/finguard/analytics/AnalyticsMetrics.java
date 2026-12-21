package com.finguard.analytics;

import java.math.BigDecimal;
import java.math.RoundingMode;

final class AnalyticsMetrics {
    private AnalyticsMetrics() {}

    static String percentage(BigDecimal numerator, BigDecimal basis) {
        if (basis.signum() == 0) return null;
        return numerator.movePointRight(2).divide(basis, 1, RoundingMode.HALF_UP).toPlainString();
    }

    static String flowState(long count, BigDecimal net) {
        if (count == 0) return "NO_ACTIVITY";
        return net.signum() < 0 ? "DEFICIT" : net.signum() > 0 ? "SAVING" : "BALANCED";
    }
}
