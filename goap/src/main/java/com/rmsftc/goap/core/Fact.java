package com.rmsftc.goap.core;

/**
 * A typed world-state fact. Facts are objects, not strings or enum
 * constants in one central place — define them next to the code that
 * cares about them, and the compiler checks every use.
 *
 * <pre>
 * public static final Fact&lt;Boolean&gt; HAS_POLLEN = Fact.of("hasPollen", false);
 * public static final Fact&lt;Integer&gt; BALLS_HELD = Fact.of("ballsHeld", 0);
 * </pre>
 */
public final class Fact<T> {
    private final String name;
    private final T defaultValue;

    private Fact(String name, T defaultValue) {
        this.name = name;
        this.defaultValue = defaultValue;
    }

    public static <T> Fact<T> of(String name, T defaultValue) {
        return new Fact<>(name, defaultValue);
    }

    public static <T> Fact<T> of(Enum<?> name, T defaultValue) {
        return new Fact<>(name.name(), defaultValue);
    }

    public String getName() {
        return name;
    }

    public T getDefaultValue() {
        return defaultValue;
    }

    @Override
    public String toString() {
        return name;
    }
}
