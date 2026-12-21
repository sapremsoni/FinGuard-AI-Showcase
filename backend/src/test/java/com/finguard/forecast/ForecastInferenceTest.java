package com.finguard.forecast;

import java.time.LocalDate;
import java.util.Collections;
import java.util.List;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ForecastInferenceTest {
    private static final LocalDate CUTOFF = LocalDate.of(2025, 1, 1);
    private static final String COMPLETE = """
        {"status":"complete","modelVersion":"rolling-v1","points":[
          {"month":"2025-01-01","estimate":"100.00","lower":"90.00","upper":"110.00","model":"last_month"}
        ],"evaluation":[{"horizon":1,"samples":5,"firstMonth":"2024-08-01","lastMonth":"2024-12-01",
          "mae":{"last_month":"10.00","mean_3":"10.00","damped_trend":"10.00","selected":"10.00"},"covered":4}]}
        """;
    private final ObjectMapper json = new ObjectMapper();

    @Test
    void acceptsSupportedForecastWithScopedDatesAndMetrics() throws Exception {
        assertTrue(valid(COMPLETE));
    }

    @Test
    void rejectsInvalidRangesMoneyDatesAndCoverage() throws Exception {
        assertFalse(valid(COMPLETE.replace("90.00", "190.00")));
        assertFalse(valid(COMPLETE.replace("100.00", "100.001")));
        assertFalse(valid(COMPLETE.replace("2025-01-01", "2025-02-01")));
        assertFalse(valid(COMPLETE.replace("2024-08-01", "2024-07-01")));
        assertFalse(valid(COMPLETE.replace("\"covered\":4", "\"covered\":6")));
        assertFalse(valid(COMPLETE.replace("last_month", "future_model")));
    }

    @Test
    void insufficientStateRequiresMatchingHistoryAndEmptyOutputs() throws Exception {
        var result = json.readTree("""
            {"status":"insufficient_data","modelVersion":"rolling-v1","points":[],"evaluation":[]}
            """);
        assertTrue(ForecastInference.valid(result, CUTOFF, List.of("100.00"), 1, 2));
        assertFalse(ForecastInference.valid(result, CUTOFF, Collections.nCopies(12, "100.00"), 1, 2));
    }

    private boolean valid(String response) throws Exception {
        return ForecastInference.valid(json.readTree(response), CUTOFF, Collections.nCopies(12, "100.00"), 1, 2);
    }
}
