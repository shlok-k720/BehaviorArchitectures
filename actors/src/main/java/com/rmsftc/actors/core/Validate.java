package com.rmsftc.actors.core;

/**
 * Shared argument checks for the actors module. Every failure names the
 * parameter, shows the bad value, and says how to fix it, so a mistake
 * fails at the call site instead of as a mystery dead letter later:
 *
 * <pre>
 * name must not be blank (was "  "); pass a non-blank name, e.g. "shooter"
 * </pre>
 */
public final class Validate {
    private Validate() {
    }

    /** Returns {@code name} if it is non-null and has non-space characters. */
    public static String requireName(String parameter, String name) {
        if (name == null) {
            throw new IllegalArgumentException(
                    parameter + " must not be null; pass a non-blank name, e.g. \"shooter\"");
        }
        if (name.trim().isEmpty()) {
            throw new IllegalArgumentException(
                    parameter + " must not be blank (was \"" + name
                            + "\"); pass a non-blank name, e.g. \"shooter\"");
        }
        return name;
    }

    /** Returns {@code value} if it is non-null. */
    public static <T> T requireNonNull(String parameter, T value, String fix) {
        if (value == null) {
            throw new IllegalArgumentException(
                    parameter + " must not be null; " + fix);
        }
        return value;
    }

    /** Returns {@code value} if it is zero or positive (timeouts, delays). */
    public static long requireNonNegative(String parameter, long value, String fix) {
        if (value < 0) {
            throw new IllegalArgumentException(
                    parameter + " must not be negative (was " + value + "); " + fix);
        }
        return value;
    }

    /** Returns {@code value} if it is positive (periods, budgets). */
    public static long requirePositive(String parameter, long value, String fix) {
        if (value <= 0) {
            throw new IllegalArgumentException(
                    parameter + " must be positive (was " + value + "); " + fix);
        }
        return value;
    }
}
