package com.finguard.forecast;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
class ForecastWorker {
    private final ForecastRuns runs;

    ForecastWorker(ForecastRuns runs) {
        this.runs = runs;
    }

    @Scheduled(fixedDelay = 500)
    void evaluate() {
        runs.evaluateNext();
    }
}
