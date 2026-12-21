package com.finguard.finance;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import static com.finguard.finance.LedgerModels.*;
import static org.junit.jupiter.api.Assertions.*;

class TransactionCursorTest {
    private final UUID id = UUID.randomUUID();
    private final LocalDate posted = LocalDate.of(2026, 2, 1);
    private final Transaction row = new Transaction(id, UUID.randomUUID(), "Checking", "INR", null, null,
        posted, Direction.EXPENSE, "0.10", "Coffee", "MANUAL", null, 0, Instant.EPOCH, Instant.EPOCH, false);

    @Test
    void dateSortRoundTripsTheDateAndTieBreaker() {
        var sort = TransactionCursor.Sort.NEWEST;
        var anchor = TransactionCursor.decode(TransactionCursor.encode("scope", sort, row), "scope", sort);
        assertEquals(posted, anchor.value());
        assertEquals(id, anchor.id());
    }

    @Test
    void amountSortRoundTripsExactMoneyAndChecksScope() {
        var sort = TransactionCursor.Sort.LOWEST;
        var encoded = TransactionCursor.encode("scope", sort, row);
        assertEquals(new BigDecimal("0.10"), TransactionCursor.decode(encoded, "scope", sort).value());
        assertThrows(LedgerFailure.class, () -> TransactionCursor.decode(encoded, "another scope", sort));
        assertThrows(LedgerFailure.class, () -> TransactionCursor.decode("not-valid", "scope", sort));
    }
}
