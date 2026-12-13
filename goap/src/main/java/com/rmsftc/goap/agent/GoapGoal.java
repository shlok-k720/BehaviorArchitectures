package com.rmsftc.goap.agent;

import com.rmsftc.goap.core.WorldState;

import java.util.function.BooleanSupplier;

/** A goal with a priority; higher priority wins when several are active. */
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

    public static Builder named(String name, WorldState state) {
        return new Builder(name, state);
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
        return world.satisfies(state);
    }

    public static final class Builder {
        private final String name;
        private final WorldState state;
        private double priority = 1;
        private BooleanSupplier activeWhen = () -> true;
        private double maxCost = Double.POSITIVE_INFINITY;

        private Builder(String name, WorldState state) {
            this.name = name;
            this.state = state;
        }

        public Builder priority(double priority) {
            this.priority = priority;
            return this;
        }

        public Builder activeWhen(BooleanSupplier activeWhen) {
            if (activeWhen == null) {
                throw new NullPointerException("activeWhen");
            }
            this.activeWhen = activeWhen;
            return this;
        }

        /**
         * Reject plans whose total cost exceeds this. When cost is
         * measured time in seconds, maxCost(30) means "only plans that
         * fit in a 30-second autonomous".
         */
        public Builder maxCost(double maxCost) {
            if (!(maxCost >= 0)) {
                throw new IllegalArgumentException(
                        "maxCost must be >= 0, was " + maxCost);
            }
            this.maxCost = maxCost;
            return this;
        }

        public GoapGoal build() {
            return new GoapGoal(this);
        }
    }
}
