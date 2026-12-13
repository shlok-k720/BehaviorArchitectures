package com.rmsftc.goap.core;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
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
 *         .requiresFalse(HAS_POLLEN)
 *         .effectTrue(HAS_POLLEN)
 *         .cost(3)
 *         .perform(() -&gt; intake.collect())
 *         .doneWhen(() -&gt; intake.hasBall())
 *         .build();
 * </pre>
 *
 * Arguments are checked as the builder is called: a blank name, a null
 * fact, or a negative/NaN cost throws immediately, naming the action.
 */
public final class GoapAction {
    private final String name;
    private final WorldState preconditions;
    private final Map<Fact<?>, Object> declaredEffects;
    private final Function<WorldState, WorldState> effects;
    private final ToDoubleFunction<WorldState> cost;
    private final Runnable perform;
    private final BooleanSupplier doneWhen;
    private final Consumer<Boolean> onEnd;

    private GoapAction(Builder builder) {
        this.name = builder.name;
        this.preconditions = builder.preconditions;
        this.declaredEffects = Collections.unmodifiableMap(
                new LinkedHashMap<>(builder.declaredEffects));
        this.effects = builder.effects;
        this.cost = builder.cost;
        this.perform = builder.perform;
        this.doneWhen = builder.doneWhen;
        this.onEnd = builder.onEnd;
    }

    public static Builder named(String name) {
        if (name == null || name.trim().isEmpty()) {
            throw new IllegalArgumentException(
                    "action name must not be null or blank, was "
                            + (name == null ? "null" : "'" + name + "'")
                            + "; pass a short label like \"collect\"");
        }
        return new Builder(name.trim());
    }

    public String getName() {
        return name;
    }

    /** Facts that must hold before this action can run. */
    public WorldState getPreconditions() {
        return preconditions;
    }

    /**
     * Facts this action declares it produces, mapped to the values it
     * sets (from {@code effect}/{@code effectTrue}/{@code effectFalse}).
     * Planner diagnostics use this to explain unreachable goals: if no
     * action declares the effect a goal needs, that is the bug to fix.
     */
    public Map<Fact<?>, Object> getDeclaredEffects() {
        return declaredEffects;
    }

    /**
     * Cost in the given state — dynamic costs read distance, time, etc.
     * Costs must be {@code >= 0} (A* assumes it; a negative cost would
     * make the planner loop or return nonsense). A dynamic cost that
     * returns a negative number or NaN throws
     * {@link IllegalStateException} naming this action.
     * {@code Double.POSITIVE_INFINITY} is allowed and means "never
     * worth planning through".
     */
    public double getCost(WorldState state) {
        Objects.requireNonNull(state, "state must not be null");
        double value = cost.applyAsDouble(state);
        if (!(value >= 0)) {
            throw new IllegalStateException("action '" + name
                    + "' returned invalid cost " + value
                    + " (costs must be >= 0 and not NaN; check its cost function)");
        }
        return value;
    }

    public double getCost() {
        return getCost(WorldState.empty());
    }

    public boolean canRun(WorldState state) {
        Objects.requireNonNull(state, "state must not be null");
        return state.satisfies(preconditions);
    }

    /** The state after this action's effects. */
    public WorldState applyEffects(WorldState state) {
        Objects.requireNonNull(state, "state must not be null");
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

    @Override
    public String toString() {
        return name;
    }

    public static final class Builder {
        private final String name;
        private WorldState preconditions = WorldState.empty();
        private final Map<Fact<?>, Object> declaredEffects = new LinkedHashMap<>();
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
            Objects.requireNonNull(fact,
                    "action '" + name + "' requires fact must not be null");
            // WorldState.with rejects null values with a named message.
            preconditions = preconditions.with(fact, value);
            return this;
        }

        /** Shortcut for {@code requires(fact, true)}. */
        public Builder requiresTrue(Fact<Boolean> fact) {
            return requires(fact, Boolean.TRUE);
        }

        /** Shortcut for {@code requires(fact, false)}. */
        public Builder requiresFalse(Fact<Boolean> fact) {
            return requires(fact, Boolean.FALSE);
        }

        public <T> Builder effect(Fact<T> fact, T value) {
            Objects.requireNonNull(fact,
                    "action '" + name + "' effect fact must not be null");
            if (value == null) {
                throw new IllegalArgumentException(
                        "action '" + name + "' effect value for fact " + fact
                                + " must not be null; use the fact's default ("
                                + fact.getDefaultValue() + ") or another real value");
            }
            declaredEffects.put(fact, value);
            Function<WorldState, WorldState> previous = effects;
            effects = state -> previous.apply(state).with(fact, value);
            return this;
        }

        /** Shortcut for {@code effect(fact, true)}. */
        public Builder effectTrue(Fact<Boolean> fact) {
            return effect(fact, Boolean.TRUE);
        }

        /** Shortcut for {@code effect(fact, false)}. */
        public Builder effectFalse(Fact<Boolean> fact) {
            return effect(fact, Boolean.FALSE);
        }

        /** Fixed cost. Must be {@code >= 0}; negative or NaN throws. */
        public Builder cost(double cost) {
            if (!(cost >= 0)) {
                throw new IllegalArgumentException(
                        "action '" + name + "' cost must be >= 0, was " + cost
                                + "; costs are compared and added by the planner, "
                                + "so use 0 for a free action or a positive number");
            }
            this.cost = state -> cost;
            return this;
        }

        /**
         * Cost computed from the world state at planning time. The
         * function must return {@code >= 0} for every state; see
         * {@link GoapAction#getCost(WorldState)}.
         */
        public Builder cost(ToDoubleFunction<WorldState> cost) {
            this.cost = Objects.requireNonNull(cost,
                    "action '" + name + "' cost function must not be null");
            return this;
        }

        public Builder perform(Runnable perform) {
            this.perform = Objects.requireNonNull(perform,
                    "action '" + name + "' perform must not be null");
            return this;
        }

        public Builder doneWhen(BooleanSupplier doneWhen) {
            this.doneWhen = Objects.requireNonNull(doneWhen,
                    "action '" + name + "' doneWhen must not be null");
            return this;
        }

        public Builder onEnd(Consumer<Boolean> onEnd) {
            this.onEnd = Objects.requireNonNull(onEnd,
                    "action '" + name + "' onEnd must not be null");
            return this;
        }

        public GoapAction build() {
            return new GoapAction(this);
        }
    }
}
