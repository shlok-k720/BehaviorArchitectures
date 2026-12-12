package com.rmsftc.goap.core;

/**
 * A typed world-state fact. A fact is identified by the object itself —
 * no name string, no enum constant in one central place. Define facts
 * next to the code that cares about them, and the compiler checks
 * every use.
 *
 * <pre>
 * public static final Fact&lt;Boolean&gt; HAS_POLLEN = Fact.of(false);
 * public static final Fact&lt;Integer&gt; BALLS_HELD = Fact.of(0);
 * </pre>
 */
public final class Fact<T> {
    private final T defaultValue;

    private Fact(T defaultValue) {
        this.defaultValue = defaultValue;
    }

    public static <T> Fact<T> of(T defaultValue) {
        return new Fact<>(defaultValue);
    }

    public T getDefaultValue() {
        return defaultValue;
    }
}
