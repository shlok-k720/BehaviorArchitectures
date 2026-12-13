package com.rmsftc.dataflow;

import java.util.Objects;

/**
 * Eager argument checks shared by the node operators. Every failure
 * names the offending value and the fix, so a wiring mistake fails at
 * graph-build time (init) instead of silently misbehaving all match.
 */
final class Checks {
    private Checks() {
    }

    static <T> T nonNull(T value, String what) {
        return Objects.requireNonNull(value, what + " must not be null");
    }

    static String name(String name, String what) {
        if (name == null || name.trim().isEmpty()) {
            throw new IllegalArgumentException(
                    what + " name must not be null or blank, was "
                            + (name == null ? "null" : "'" + name + "'")
                            + "; pass a short label like \"shooterSpeed\"");
        }
        return name;
    }

    /** Rejects NaN (comparisons against it are always false). */
    static double notNaN(double value, String what) {
        if (Double.isNaN(value)) {
            throw new IllegalArgumentException(
                    what + " must not be NaN; NaN comparisons are always false, "
                            + "so check where the value comes from");
        }
        return value;
    }

    /** Rejects NaN and infinities (gains, bounds that must be real numbers). */
    static double finite(double value, String what) {
        if (Double.isNaN(value) || Double.isInfinite(value)) {
            throw new IllegalArgumentException(
                    what + " must be a finite number, was " + value);
        }
        return value;
    }

    static double nonNegative(double value, String what) {
        if (!(value >= 0)) {
            throw new IllegalArgumentException(
                    what + " must be >= 0, was " + value
                            + "; pass 0 or a positive number");
        }
        return value;
    }

    static long nonNegative(long value, String what) {
        if (value < 0) {
            throw new IllegalArgumentException(
                    what + " must be >= 0, was " + value
                            + "; pass 0 or a positive number");
        }
        return value;
    }

    static int atLeast(int value, int minimum, String what) {
        if (value < minimum) {
            throw new IllegalArgumentException(
                    what + " must be >= " + minimum + ", was " + value);
        }
        return value;
    }
}
