package com.rmsftc.goap.core;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

/** A snapshot of fact values. Immutable; {@link #with} returns a copy. */
public final class WorldState {
    private final Map<Fact<?>, Object> values;

    private WorldState(Map<Fact<?>, Object> values) {
        this.values = values;
    }

    public static WorldState empty() {
        return new WorldState(new HashMap<>());
    }

    public <T> T get(Fact<T> fact) {
        Object value = values.get(fact);
        @SuppressWarnings("unchecked")
        T typed = value == null ? fact.getDefaultValue() : (T) value;
        return typed;
    }

    public <T> WorldState with(Fact<T> fact, T value) {
        Map<Fact<?>, Object> copy = new HashMap<>(values);
        copy.put(fact, value);
        return new WorldState(copy);
    }

    /** True when every fact in {@code goal} matches this state. */
    public boolean satisfies(WorldState goal) {
        for (Map.Entry<Fact<?>, Object> entry : goal.values.entrySet()) {
            if (!Objects.equals(get(entry.getKey()), entry.getValue())) {
                return false;
            }
        }
        return true;
    }

    public Map<Fact<?>, Object> asMap() {
        return new HashMap<>(values);
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof WorldState
                && values.equals(((WorldState) other).values);
    }

    @Override
    public int hashCode() {
        return values.hashCode();
    }

    @Override
    public String toString() {
        return values.toString();
    }
}
