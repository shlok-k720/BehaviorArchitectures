package com.rmsftc.dataflow;

import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/** A {@link Node} of boolean, with logic operators and debounce. */
public class BooleanNode extends Node<Boolean> {
    @Override
    public BooleanNode named(String name) {
        super.named(name);
        return this;
    }

    private final BooleanSupplier compute;

    private BooleanNode(BooleanSupplier compute) {
        this.compute = compute;
    }

    @Override
    protected Boolean compute() {
        return compute.getAsBoolean();
    }

    public boolean getAsBoolean() {
        return get();
    }

    public static BooleanNode source(BooleanSupplier supplier) {
        return new BooleanNode(supplier);
    }

    public static BooleanNode constant(boolean value) {
        return new BooleanNode(() -> value);
    }

    public BooleanNode and(BooleanNode other) {
        return new BooleanNode(() -> getAsBoolean() && other.getAsBoolean());
    }

    public BooleanNode or(BooleanNode other) {
        return new BooleanNode(() -> getAsBoolean() || other.getAsBoolean());
    }

    public BooleanNode negate() {
        return new BooleanNode(() -> !getAsBoolean());
    }

    /** True only after the input has held true continuously for {@code millis}. */
    public BooleanNode debounce(long millis) {
        long[] since = {-1};
        Dataflow.registerReset(() -> since[0] = -1);
        return new BooleanNode(() -> {
            if (!getAsBoolean()) {
                since[0] = -1;
                return false;
            }
            if (since[0] < 0) since[0] = System.currentTimeMillis();
            return System.currentTimeMillis() - since[0] >= millis;
        });
    }

    /** True for one tick on the rising edge. */
    public BooleanNode risingEdge() {
        boolean[] previous = {false};
        Dataflow.registerReset(() -> previous[0] = false);
        return new BooleanNode(() -> {
            boolean current = getAsBoolean();
            boolean edge = current && !previous[0];
            previous[0] = current;
            return edge;
        });
    }

    /** True for one tick on the falling edge. */
    public BooleanNode fallingEdge() {
        boolean[] previous = {false};
        Dataflow.registerReset(() -> previous[0] = false);
        return new BooleanNode(() -> {
            boolean current = getAsBoolean();
            boolean edge = !current && previous[0];
            previous[0] = current;
            return edge;
        });
    }

    /** True for one tick whenever the value changes. */
    public BooleanNode changed() {
        return risingEdge().or(fallingEdge());
    }

    public BooleanNode subscribeBoolean(Consumer<Boolean> consumer) {
        subscribe(consumer);
        return this;
    }
}
