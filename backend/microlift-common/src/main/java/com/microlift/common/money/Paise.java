package com.microlift.common.money;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Money in MicroLift is a whole number of paise ({@code long}), in the database and in
 * every calculation. Rupees with decimals appear only at the edges, where the current web
 * app still sends and reads them; this class is the one place that converts.
 */
public final class Paise {

    public static final String CURRENCY = "INR";

    private Paise() {
    }

    /** Converts a rupee amount to paise, rounding half up to the nearest paisa. */
    public static long fromRupees(double rupees) {
        if (Double.isNaN(rupees) || Double.isInfinite(rupees)) {
            throw new IllegalArgumentException("Amount is not a number");
        }
        return BigDecimal.valueOf(rupees).setScale(2, RoundingMode.HALF_UP).movePointRight(2).longValueExact();
    }

    /** Converts paise to rupees for display. Never use the result in a calculation. */
    public static double toRupees(long paise) {
        return BigDecimal.valueOf(paise, 2).doubleValue();
    }
}
