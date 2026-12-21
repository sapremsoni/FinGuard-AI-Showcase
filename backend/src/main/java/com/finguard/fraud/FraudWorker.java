package com.finguard.fraud;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
class FraudWorker {
    private final FraudEvaluations evaluations;

    FraudWorker(FraudEvaluations evaluations) {
        this.evaluations = evaluations;
    }

    @Scheduled(fixedDelay = 500)
    void drain() {
        for (int i = 0; i < 20; i++) {
            if (!evaluations.evaluateNext()) return;
        }
    }
}
