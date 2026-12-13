package com.rmsftc.goap.core;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * A snapshot of fact values. Immutable; {@link #with} returns a copy.
 * Facts not set read as their default. Named facts print readably:
 * {@code {hasPollen=true, scored=1}}.
 *
 * <pre>
 * WorldState start = WorldState.empty().withTrue(HAS_POLLEN);
 * WorldState goal = WorldState.builder().set(SCORED, 1).build();
 * </pre>
 */
public final class WorldState {
    private final Map<Fact<?>, Object> values;

    private WorldState(Map<Fact<?>, Object> values) {
        this.values = values;
    }

    public static WorldState empty() {
        return new WorldState(new HashMap<>());
    }

    public static Builder builder() {
        return new Builder();
    }

    public <T> T get(Fact<T> fact) {
        Objects.requireNonNull(fact, "fact must not be null");
        Object value = values.get(fact);
        @SuppressWarnings("unchecked")
        T typed = value == null ? fact.getDefaultValue() : (T) value;
        return typed;
    }

    /** True if {@code fact} was set explicitly (vs. reading as its default). */
    public boolean isSet(Fact<?> fact) {
        Objects.requireNonNull(fact, "fact must not be null");
        return values.containsKey(fact);
    }

    /** Number of facts set explicitly in this state. */
    public int size() {
        return values.size();
    }

    public boolean isEmpty() {
        return values.isEmpty();
    }

    public <T> WorldState with(Fact<T> fact, T value) {
        Objects.requireNonNull(fact, "fact must not be null");
        if (value == null) {
            throw new IllegalArgumentException(
                    "value for fact " + fact + " must not be null; "
                            + "null is indistinguishable from \"never set\" — "
                            + "use the fact's default (" + fact.getDefaultValue()
                            + ") or another real value");
        }
        Map<Fact<?>, Object> copy = new HashMap<>(values);
        copy.put(fact, value);
        return new WorldState(copy);
    }

    /** Copy with {@code fact} true: {@code state.withTrue(HAS_POLLEN)}. */
    public WorldState withTrue(Fact<Boolean> fact) {
        return with(fact, Boolean.TRUE);
    }

    /** Copy with {@code fact} false. */
    public WorldState withFalse(Fact<Boolean> fact) {
        return with(fact, Boolean.FALSE);
    }

    /** True when every fact in {@code goal} matches this state. */
    public boolean satisfies(WorldState goal) {
        return unsatisfiedFacts(goal).isEmpty();
    }

    /**
     * The facts in {@code goal} that this state does not match yet,
     * mapped to the values the goal wants. Empty exactly when
     * {@link #satisfies} is true. This is what planner diagnostics
     * name when a goal is unreachable.
     */
    public Map<Fact<?>, Object> unsatisfiedFacts(WorldState goal) {
        Objects.requireNonNull(goal, "goal state must not be null");
        Map<Fact<?>, Object> missing = new LinkedHashMap<>();
        for (Map.Entry<Fact<?>, Object> entry : sortedEntries(goal.values)) {
            if (!Objects.equals(get(entry.getKey()), entry.getValue())) {
                missing.put(entry.getKey(), entry.getValue());
            }
        }
        return missing;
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

    /**
     * {@code {hasPollen=true, scored=1}} — named facts by name, sorted
     * by name so output is stable; unnamed facts after, by id.
     */
    @Override
    public String toString() {
        StringBuilder out = new StringBuilder("{");
        boolean first = true;
        for (Map.Entry<Fact<?>, Object> entry : sortedEntries(values)) {
            if (!first) out.append(", ");
            first = false;
            out.append(entry.getKey()).append('=').append(entry.getValue());
        }
        return out.append('}').toString();
    }

    /** Named facts first (alphabetical), then unnamed; stable printing. */
    static List<Map.Entry<Fact<?>, Object>> sortedEntries(Map<Fact<?>, Object> map) {
        List<Map.Entry<Fact<?>, Object>> entries = new ArrayList<>(map.entrySet());
        entries.sort(Comparator
                .comparing((Map.Entry<Fact<?>, Object> e) -> e.getKey().getName() == null)
                .thenComparing(e -> String.valueOf(e.getKey())));
        return entries;
    }

    /** Builds a {@link WorldState} fact by fact. */
    public static final class Builder {
        private WorldState state = WorldState.empty();

        private Builder() {
        }

        public <T> Builder set(Fact<T> fact, T value) {
            state = state.with(fact, value);
            return this;
        }

        public Builder setTrue(Fact<Boolean> fact) {
            state = state.withTrue(fact);
            return this;
        }

        public Builder setFalse(Fact<Boolean> fact) {
            state = state.withFalse(fact);
            return this;
        }

        /** Merges every fact set in {@code other} into this builder. */
        public Builder setAll(WorldState other) {
            Objects.requireNonNull(other, "state must not be null");
            for (Map.Entry<Fact<?>, Object> entry : other.values.entrySet()) {
                @SuppressWarnings("unchecked")
                Fact<Object> fact = (Fact<Object>) entry.getKey();
                state = state.with(fact, entry.getValue());
            }
            return this;
        }

        public WorldState build() {
            return state;
        }
    }
}
