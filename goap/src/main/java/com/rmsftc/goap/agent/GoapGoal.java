package com.rmsftc.goap.agent;

import com.rmsftc.goap.core.WorldState;

import java.util.function.BooleanSupplier;

/** A goal with a priority; higher priority wins when several are active. */
public final class GoapGoal {
    private final String name;
    private final WorldState state;
    private final double priority;
    private final BooleanSupplier activeWhen;

    private GoapGoal(Builder builder) {
        this.name = builder.name;
        this.state = builder.state;
        this.priority = builder.priority;
        this.activeWhen = builder.activeWhen;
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

        private Builder(String name, WorldState state) {
            this.name = name;
            this.state = state;
        }

        public Builder priority(double priority) {
            this.priority = priority;
            return this;
        }

        public Builder activeWhen(BooleanSupplier activeWhen) {
            this.activeWhen = activeWhen;
            return this;
        }

        public GoapGoal build() {
            return new GoapGoal(this);
        }
    }
}
