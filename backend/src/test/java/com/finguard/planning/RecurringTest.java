package com.finguard.planning;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class RecurringTest {
    @Test
    void identifiesCalendarMonthlySequenceDespiteUnequalMonthLengths() {
        assertEquals(Recurring.Cadence.MONTHLY,Recurring.detect(List.of(
            payment("2025-03-31","10.00"),payment("2025-02-28","10.00"),payment("2025-01-31","10.00"))));
        assertEquals(LocalDate.of(2025,2,28),Recurring.Cadence.MONTHLY.next(LocalDate.of(2025,1,31)));
    }

    @Test
    void requiresRepeatableDatesAndAmountsBeforeOfferingCandidate() {
        assertNull(Recurring.detect(List.of(payment("2025-03-10","10.00"),payment("2025-02-10","10.00"))));
        assertNull(Recurring.detect(List.of(payment("2025-03-10","11.00"),payment("2025-02-10","10.00"),
            payment("2025-01-10","10.00"))));
        assertNull(Recurring.detect(List.of(payment("2025-03-10","10.00"),payment("2025-03-10","10.00"),
            payment("2025-02-10","10.00"))));
    }

    @Test
    void identifiesWeeklyAndYearlyIntervalsIndependently() {
        assertEquals(Recurring.Cadence.WEEKLY,Recurring.detect(List.of(payment("2025-03-15","0.10"),
            payment("2025-03-08","0.10"),payment("2025-03-01","0.10"))));
        assertEquals(Recurring.Cadence.YEARLY,Recurring.detect(List.of(payment("2025-03-01","25"),
            payment("2024-03-01","25"),payment("2023-03-01","25"))));
    }

    private static Recurring.Payment payment(String date,String amount) {
        return new Recurring.Payment(UUID.randomUUID(),"Fixture",new BigDecimal(amount),LocalDate.parse(date),
            new Recurring.Key("fixture","INR"));
    }
}
