package com.claimsaathi.shared;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Collection;

/** Rupee amounts, always held at two decimal places. */
public final class Money {
    public static final BigDecimal ZERO = new BigDecimal("0.00");
    private static final int MAX_WHOLE_DIGITS = 10;

    private Money() {
    }

    /** Checks an amount from outside the system and normalises it to paise. */
    public static BigDecimal require(BigDecimal value, String field) {
        return requireDecimal(value, field, 2).setScale(2, RoundingMode.UNNECESSARY);
    }

    /**
     * Checks size before any arithmetic: a tiny input such as 1e999999999 would otherwise
     * expand to a billion digits.
     */
    public static BigDecimal requireDecimal(BigDecimal value, String field, int maxDecimals) {
        if (value == null) {
            throw new InvalidClaimException(field + " is required");
        }
        if (value.signum() < 0) {
            throw new InvalidClaimException(field + " must not be negative");
        }
        BigDecimal stripped = value.stripTrailingZeros();
        long wholeDigits = (long) stripped.precision() - stripped.scale();
        if (wholeDigits > MAX_WHOLE_DIGITS || stripped.scale() > maxDecimals) {
            throw new InvalidClaimException(field + " is too large or has more than " + maxDecimals + " decimal places");
        }
        return value;
    }

    public static BigDecimal round(BigDecimal value) {
        return value.setScale(2, RoundingMode.HALF_UP);
    }

    /** For people in India: 164000.00 becomes Rs. 1,64,000. Paise are shown only when there are some. */
    public static String rupees(BigDecimal value) {
        String[] parts = round(value).toPlainString().split("\\.");
        return "Rs. " + parts[0].replaceAll("(\\d)(?=(\\d\\d)+\\d$)", "$1,") + (parts[1].equals("00") ? "" : "." + parts[1]);
    }

    public static BigDecimal sum(Collection<BigDecimal> values) {
        return values.stream().reduce(ZERO, BigDecimal::add);
    }

    public static boolean isPositive(BigDecimal value) {
        return value.signum() > 0;
    }
}
