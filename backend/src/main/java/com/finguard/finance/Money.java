package com.finguard.finance;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Currency;
import java.util.regex.Pattern;

public final class Money {
    private static final Pattern DECIMAL = Pattern.compile("-?(?:0|[1-9][0-9]{0,14})(?:\\.[0-9]{1,4})?");

    private Money() {}

    public static int scale(String code) {
        try {
            int digits = Currency.getInstance(code).getDefaultFractionDigits();
            if (digits >= 0 && digits <= 4) return digits;
        } catch (IllegalArgumentException unknown) {
            // Report unsupported codes through the same validation path.
        }
        throw LedgerFailure.invalid("Use an ISO 4217 currency with a supported minor-unit scale.");
    }

    public static BigDecimal parse(String literal, String currency, boolean positiveOnly) {
        if (literal == null || !DECIMAL.matcher(literal).matches()) {
            throw LedgerFailure.invalid("Use a decimal amount without grouping separators or exponents.");
        }
        int digits = scale(currency);
        BigDecimal value = new BigDecimal(literal);
        if (value.scale() > digits) {
            throw LedgerFailure.invalid("Use at most " + digits + " fractional digits for " + currency + ".");
        }
        if (positiveOnly && value.signum() <= 0) {
            throw LedgerFailure.invalid("Transaction amounts must be greater than zero.");
        }
        return value.setScale(digits);
    }

    public static String format(BigDecimal value, String currency) {
        return value.setScale(scale(currency), RoundingMode.UNNECESSARY).toPlainString();
    }
}
