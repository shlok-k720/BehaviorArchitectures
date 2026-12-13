package com.rmsftc.cmd2.validation;

import java.util.Collection;

/**
 * Eager argument checks shared by the cmd2 user API. Every check runs at
 * the call site — when the command/stream/script is built, not on the
 * robot mid-match — and throws {@link IllegalArgumentException} naming
 * the bad value and the fix:
 *
 * <pre>
 * Streams.waitMs(-500)
 * // IllegalArgumentException: waitMs: millis must not be negative
 * // (was -500); pass 0 or more, e.g. waitMs(500)
 * </pre>
 *
 * Nulls are reported the same way (not as a bare
 * {@link NullPointerException} from deep inside the scheduler), so one
 * {@code catch (IllegalArgumentException)} covers bad configuration.
 * You can use these in your own factories too.
 */
public final class Validate {
    private Validate() {
    }

    /** Returns {@code value}, or throws naming {@code what} and the fix. */
    public static <T> T notNull(T value, String what) {
        if (value == null) {
            throw new IllegalArgumentException(
                    what + " must not be null; pass a real value instead of null");
        }
        return value;
    }

    /** Returns {@code value}, or throws if it is null or all whitespace. */
    public static String name(String value, String what) {
        if (value == null) {
            throw new IllegalArgumentException(
                    what + " must not be null; pass a non-blank name, e.g. \"spinup\"");
        }
        if (value.trim().isEmpty()) {
            throw new IllegalArgumentException(
                    what + " must not be blank (was \"" + value
                            + "\"); pass a non-blank name, e.g. \"spinup\"");
        }
        return value;
    }

    /** Returns {@code millis}, or throws if it is negative. */
    public static long durationMs(long millis, String what) {
        if (millis < 0) {
            throw new IllegalArgumentException(
                    what + " must not be negative (was " + millis
                            + " ms); pass 0 or more milliseconds");
        }
        return millis;
    }

    /**
     * Converts seconds to milliseconds, or throws if negative, NaN, or
     * infinite. Rounds to the nearest millisecond.
     */
    public static long secondsToMs(double seconds, String what) {
        if (Double.isNaN(seconds) || Double.isInfinite(seconds) || seconds < 0) {
            throw new IllegalArgumentException(
                    what + " must be a finite number of seconds, 0 or more (was "
                            + seconds + "); pass e.g. 0.5 for half a second");
        }
        return Math.round(seconds * 1000.0);
    }

    /** Returns {@code count}, or throws if it is negative. */
    public static long count(long count, String what) {
        if (count < 0) {
            throw new IllegalArgumentException(
                    what + " must not be negative (was " + count
                            + "); pass 0 or more");
        }
        return count;
    }

    /** Returns {@code count}, or throws if it is less than 1. */
    public static int atLeastOne(int count, String what) {
        if (count < 1) {
            throw new IllegalArgumentException(
                    what + " must be at least 1 (was " + count + "); pass 1 or more");
        }
        return count;
    }

    /**
     * Checks an array argument and every element, naming the index of a
     * null element. Returns the array.
     */
    public static <T> T[] noNulls(T[] values, String what) {
        notNull(values, what);
        for (int i = 0; i < values.length; i++) {
            if (values[i] == null) {
                throw new IllegalArgumentException(
                        what + "[" + i + "] must not be null; remove the null"
                                + " or pass a real value at index " + i);
            }
        }
        return values;
    }

    /**
     * Checks a collection argument and every element, naming the index
     * of a null element. Returns the collection.
     */
    public static <T, C extends Collection<T>> C noNulls(C values, String what) {
        notNull(values, what);
        int i = 0;
        for (T value : values) {
            if (value == null) {
                throw new IllegalArgumentException(
                        what + "[" + i + "] must not be null; remove the null"
                                + " or pass a real value at index " + i);
            }
            i++;
        }
        return values;
    }
}
