package com.rmsftc.goap.agent;

import com.rmsftc.goap.core.Fact;
import com.rmsftc.goap.core.WorldState;

import java.util.Objects;
import java.util.function.BooleanSupplier;

/**
 * A goal with a priority; higher priority wins when several are active.
 * Set the goal facts directly on the builder — no pre-built
 * {@link WorldState} needed:
 *
 * <pre>
 * GoapGoal score = GoapGoal.named("score")
 *         .set(SCORED, 1)
 *         .priority(2)
 *         .maxCost(30)          // only plans that fit a 30s autonomous
 *         .build();
 * </pre>
 */
public final class GoapGoal {
    private final String name;
    private final WorldState state;
    private final double priority;
    private final BooleanSupplier activeWhen;
    private final double maxCost;

    private GoapGoal(Builder builder) {
        this.name = builder.name;
        this.state = builder.state;
        this.priority = builder.priority;
        this.activeWhen = builder.activeWhen;
        this.maxCost = builder.maxCost;
    }

    /** A goal whose facts are set on the builder with {@code set}/{@code setTrue}. */
    public static Builder named(String name) {
        return new Builder(checkName(name), WorldState.empty());
    }

    /** A goal from a pre-built state; the builder can still add facts. */
    public static Builder named(String name, WorldState state) {
        Objects.requireNonNull(state,
                "goal state must not be null; use named(name) and set facts "
                        + "on the builder, or pass WorldState.empty()");
        return new Builder(checkName(name), state);
    }

    private static String checkName(String name) {
        if (name == null || name.trim().isEmpty()) {
            throw new IllegalArgumentException(
                    "goal name must not be null or blank, was "
                            + (name == null ? "null" : "'" + name + "'")
                            + "; pass a short label like \"score\"");
        }
        return name.trim();
    }

    public String getName() {
        return name;
    }

    public WorldState getState() {
        return state;
    }

    public double getPriority() {
        return priority;
    }

    /** Plans costing more than this are rejected. Infinity = no cap. */
    public double getMaxCost() {
        return maxCost;
    }

    public boolean isActive() {
        return activeWhen.getAsBoolean();
    }

    public boolean isSatisfied(WorldState world) {
        Objects.requireNonNull(world, "world state must not be null");
        return world.satisfies(state);
    }

    @Override
    public String toString() {
        return "GoapGoal(" + name + ", " + state + ", priority=" + priority + ")";
    }

    public static final class Builder {
        private final String name;
        private WorldState state;
        private double priority = 1;
        private BooleanSupplier activeWhen = () -> true;
        private double maxCost = Double.POSITIVE_INFINITY;

        private Builder(String name, WorldState state) {
            this.name = name;
            this.state = state;
        }

        /** Adds a goal fact: {@code .set(SCORED, 1)}. */
        public <T> Builder set(Fact<T> fact, T value) {
            Objects.requireNonNull(fact,
                    "goal '" + name + "' fact must not be null");
            state = state.with(fact, value);
            return this;
        }

        /** Adds a goal fact that must be true: {@code .setTrue(HAS_POLLEN)}. */
        public Builder setTrue(Fact<Boolean> fact) {
            return set(fact, Boolean.TRUE);
        }

        /** Adds a goal fact that must be false. */
        public Builder setFalse(Fact<Boolean> fact) {
            return set(fact, Boolean.FALSE);
        }

        /** Merges every fact set in {@code state} into this goal. */
        public Builder state(WorldState state) {
            Objects.requireNonNull(state,
                    "goal '" + name + "' state must not be null");
            this.state = WorldState.builder()
                    .setAll(this.state).setAll(state).build();
            return this;
        }

        /** Higher priority wins when several goals are active. Must not be NaN. */
        public Builder priority(double priority) {
            if (Double.isNaN(priority)) {
                throw new IllegalArgumentException(
                        "goal '" + name + "' priority must not be NaN; "
                                + "NaN comparisons are always false, so the goal "
                                + "would never win — use a real number (default 1)");
            }
            this.priority = priority;
            return this;
        }

        public Builder activeWhen(BooleanSupplier activeWhen) {
            this.activeWhen = Objects.requireNonNull(activeWhen,
                    "goal '" + name + "' activeWhen must not be null");
            return this;
        }

        /**
         * Reject plans whose total cost exceeds this. When cost is
         * measured time in seconds, maxCost(30) means "only plans that
         * fit in a 30-second autonomous". Must be {@code >= 0}.
         */
        public Builder maxCost(double maxCost) {
            if (!(maxCost >= 0)) {
                throw new IllegalArgumentException(
                        "goal '" + name + "' maxCost must be >= 0, was " + maxCost
                                + "; use Double.POSITIVE_INFINITY for no cap");
            }
            this.maxCost = maxCost;
            return this;
        }

        public GoapGoal build() {
            return new GoapGoal(this);
        }
    }
}
