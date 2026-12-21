package com.finguard.simulator;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Random;

import static com.finguard.simulator.VirtualBank.Scenario.*;
import static org.assertj.core.api.Assertions.assertThat;

class VirtualBankTest {
    @Test
    void generatedScenariosUseDistinctNormalAndSuspiciousAmountRanges() {
        Random random = new Random(73);
        for (int sample = 0; sample < 100; sample++) {
            assertThat(NORMAL_DEPOSIT.generateAmount(random)).isBetween(new BigDecimal("25"), new BigDecimal("150"));
            assertThat(NORMAL_PURCHASE.generateAmount(random)).isBetween(new BigDecimal("3"), new BigDecimal("40"));
            assertThat(SUSPICIOUS_SPIKE.generateAmount(random)).isBetween(new BigDecimal("5000"), new BigDecimal("12000"));
            assertThat(SUSPICIOUS_TRANSFER.generateAmount(random)).isBetween(new BigDecimal("2500"), new BigDecimal("6000"));
        }
    }
}
