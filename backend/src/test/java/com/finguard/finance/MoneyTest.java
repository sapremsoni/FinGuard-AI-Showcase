package com.finguard.finance;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class MoneyTest {
    @Test
    void addsAmountsBeyondTheStoragePrecisionWithoutRounding() {
        var start = Money.parse("999999999999999.99", "INR", false);
        var credit = Money.parse("0.01", "INR", true);
        assertEquals("1000000000000000.00", Money.format(start.add(credit), "INR"));
    }

    @Test
    void honorsZeroThreeAndFourDecimalCurrencyScales() {
        assertEquals("17", Money.format(Money.parse("17", "JPY", true), "JPY"));
        assertEquals("1.230", Money.format(Money.parse("1.23", "KWD", true), "KWD"));
        assertEquals("-0.0001", Money.format(Money.parse("-0.0001", "CLF", false), "CLF"));
    }

    @Test
    void rejectsUnrepresentableMoneyInsteadOfRounding() {
        for (String invalid : new String[]{"1.001", "1e2", "1,000", "1000000000000000", "-1", "0"}) {
            assertThrows(LedgerFailure.class, () -> Money.parse(invalid, "INR", true));
        }
        assertThrows(LedgerFailure.class, () -> Money.parse("1.0", "JPY", true));
        assertThrows(LedgerFailure.class, () -> Money.parse("1", "ZZZ", true));
    }
}
