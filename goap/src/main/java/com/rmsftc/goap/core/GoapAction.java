package com.rmsftc.goap.core;

import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.ToDoubleFunction;

/**
 * One thing the agent can do: preconditions that must hold, effects it
 * produces, a cost for planning, and the work itself.
 *
 * <pre>
 * GoapAction collect = GoapAction.named("collect")
 *         .requires(HAS_POLLEN, false)
 *         .effect(HAS_POLLEN, true)
 *         .cost(3)
 *         .perform(() -&gt; intake.collect())
 *         .doneWhen(() -&gt; intake.hasBall())
 *         .build();
 * </pre>
 */
public final class GoapAction {
    private final String name;
    private final WorldState preconditions;
    private final Function<WorldState, WorldState> effects;
    private final ToDoubleFunction<WorldState> cost;
    private final Runnable perform;
    private final BooleanSupplier doneWhen;
    private final Consumer<Boolean> onEnd;

    private GoapAction(Builder builder) {
        this.name = builder.name;
        this.preconditions = builder.preconditions;
        this.effects = builder.effects;
        this.cost = builder.cost;
        this.perform = builder.perform;
        this.doneWhen = builder.doneWhen;
        this.onEnd = builder.onEnd;
    }

    public static Builder named(String name) {
        return new Builder(name);
    }

    public String getName() {
        return name;
    }

    /** Cost in the given state — dynamic costs read distance, time, etc. */
    public double getCost(WorldState state) {
        return cost.applyAsDouble(state);
    }

    public double getCost() {
        return getCost(WorldState.empty());
    }

    public boolean canRun(WorldState state) {
        return state.satisfies(preconditions);
    }

    /** The state after this action's effects. */
    public WorldState applyEffects(WorldState state) {
        return effects.apply(state);
    }

    public void perform() {
        perform.run();
    }

    public boolean isDone() {
        return doneWhen.getAsBoolean();
    }

    /** Called when the action ends; true if it finished, false if aborted. */
    public void end(boolean finished) {
        onEnd.accept(finished);
    }

    public static final class Builder {
        private final String name;
        private WorldState preconditions = WorldState.empty();
        private Function<WorldState, WorldState> effects = state -> state;
        private ToDoubleFunction<WorldState> cost = state -> 1;
        private Runnable perform = () -> {
        };
        private BooleanSupplier doneWhen = () -> true;
        private Consumer<Boolean> onEnd = finished -> {
        };

        private Builder(String name) {
            this.name = name;
        }

        public <T> Builder requires(Fact<T> fact, T value) {
            preconditions = preconditions.with(fact, value);
            return this;
        }

        public <T> Builder effect(Fact<T> fact, T value) {
            Function<WorldState, WorldState> previous = effects;
            effects = state -> previous.apply(state).with(fact, value);
            return this;
        }

        public Builder cost(double cost) {
            this.cost = state -> cost;
            return this;
        }

        /** Cost computed from the world state at planning time. */
        public Builder cost(ToDoubleFunction<WorldState> cost) {
            this.cost = cost;
            return this;
        }

        public Builder perform(Runnable perform) {
            this.perform = perform;
            return this;
        }

        public Builder doneWhen(BooleanSupplier doneWhen) {
            this.doneWhen = doneWhen;
            return this;
        }

        public Builder onEnd(Consumer<Boolean> onEnd) {
            this.onEnd = onEnd;
            return this;
        }

        public GoapAction build() {
            return new GoapAction(this);
        }
    }
}
