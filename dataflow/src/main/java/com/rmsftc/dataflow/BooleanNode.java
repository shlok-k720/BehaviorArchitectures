package com.rmsftc.dataflow;

import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * A {@link Node} of boolean, with logic operators, debounce, edges, and
 * toggle. Combine conditions with {@link #all} / {@link #any} instead
 * of long {@code and}/{@code or} chains:
 *
 * <pre>
 * BooleanNode ready = BooleanNode.all(spunUp, hasPollen, aligned)
 *         .debounce(100);
 * BooleanNode intakeOn = gamepadA.risingEdge().toggle();
 * </pre>
 */
public class BooleanNode extends Node<Boolean> {
    @Override
    public BooleanNode named(String name) {
        super.named(name);
        return this;
    }

    private final BooleanSupplier compute;

    private BooleanNode(BooleanSupplier compute) {
        this(Dataflow.runtime(), compute);
    }

    private BooleanNode(IDataflowRuntime runtime, BooleanSupplier compute) {
        super(runtime);
        this.compute = Checks.nonNull(compute, "supplier");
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

    /** A source node on {@code runtime}; derived nodes stay on it. */
    public static BooleanNode source(IDataflowRuntime runtime, BooleanSupplier supplier) {
        return new BooleanNode(runtime, supplier);
    }

    public static BooleanNode constant(boolean value) {
        return new BooleanNode(() -> value);
    }

    /** A constant node on {@code runtime}. */
    public static BooleanNode constant(IDataflowRuntime runtime, boolean value) {
        return new BooleanNode(runtime, () -> value);
    }

    // ---- logic ----

    public BooleanNode and(BooleanNode other) {
        Checks.nonNull(other, "and other node");
        requireSameRuntime(other);
        return new BooleanNode(runtime(), () -> getAsBoolean() && other.getAsBoolean());
    }

    public BooleanNode or(BooleanNode other) {
        Checks.nonNull(other, "or other node");
        requireSameRuntime(other);
        return new BooleanNode(runtime(), () -> getAsBoolean() || other.getAsBoolean());
    }

    /** True when exactly one of this and {@code other} is true. */
    public BooleanNode xor(BooleanNode other) {
        Checks.nonNull(other, "xor other node");
        requireSameRuntime(other);
        return new BooleanNode(runtime(), () -> getAsBoolean() ^ other.getAsBoolean());
    }

    public BooleanNode negate() {
        return new BooleanNode(runtime(), () -> !getAsBoolean());
    }

    /**
     * True only while every given node is true. All nodes must share
     * one runtime, and at least one node is required (an empty
     * {@code all()} is almost always a wiring mistake).
     */
    public static BooleanNode all(BooleanNode... nodes) {
        BooleanNode[] checked = checkNodes(nodes, "all");
        return new BooleanNode(checked[0].runtime(), () -> {
            for (BooleanNode node : checked) {
                if (!node.getAsBoolean()) return false;
            }
            return true;
        });
    }

    /** True while at least one given node is true. See {@link #all}. */
    public static BooleanNode any(BooleanNode... nodes) {
        BooleanNode[] checked = checkNodes(nodes, "any");
        return new BooleanNode(checked[0].runtime(), () -> {
            for (BooleanNode node : checked) {
                if (node.getAsBoolean()) return true;
            }
            return false;
        });
    }

    private static BooleanNode[] checkNodes(BooleanNode[] nodes, String what) {
        Checks.nonNull(nodes, what + " nodes");
        if (nodes.length == 0) {
            throw new IllegalArgumentException(
                    what + "() needs at least one BooleanNode, got none; "
                            + "pass the conditions to combine, e.g. " + what + "(a, b)");
        }
        for (int i = 0; i < nodes.length; i++) {
            if (nodes[i] == null) {
                throw new IllegalArgumentException(
                        what + "() node at index " + i + " is null; "
                                + "check that every condition was built before combining");
            }
            nodes[0].requireSameRuntime(nodes[i]);
        }
        return nodes.clone();
    }

    // ---- mapping to numbers ----

    /** {@code whenTrue} while true, {@code whenFalse} otherwise (e.g. a feedforward switch). */
    public DoubleNode mapToDouble(double whenTrue, double whenFalse) {
        Checks.notNaN(whenTrue, "mapToDouble whenTrue");
        Checks.notNaN(whenFalse, "mapToDouble whenFalse");
        return DoubleNode.source(runtime(), () -> getAsBoolean() ? whenTrue : whenFalse);
    }

    /** {@code whenTrue} while true, {@code whenFalse} otherwise. */
    public IntNode mapToInt(int whenTrue, int whenFalse) {
        return IntNode.source(runtime(), () -> getAsBoolean() ? whenTrue : whenFalse);
    }

    /** {@code whenTrue} while true, {@code whenFalse} otherwise. */
    public LongNode mapToLong(long whenTrue, long whenFalse) {
        return LongNode.source(runtime(), () -> getAsBoolean() ? whenTrue : whenFalse);
    }

    // ---- stateful operators ----

    /**
     * True only after the input has held true continuously for
     * {@code millis}. {@code millis} must be {@code >= 0}
     * (0 passes the input through).
     */
    public BooleanNode debounce(long millis) {
        Checks.nonNegative(millis, "debounce millis");
        long[] since = {-1};
        runtime().registerReset(() -> since[0] = -1);
        return new BooleanNode(runtime(), () -> {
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
        runtime().registerReset(() -> previous[0] = false);
        return new BooleanNode(runtime(), () -> {
            boolean current = getAsBoolean();
            boolean edge = current && !previous[0];
            previous[0] = current;
            return edge;
        });
    }

    /** True for one tick on the falling edge. */
    public BooleanNode fallingEdge() {
        boolean[] previous = {false};
        runtime().registerReset(() -> previous[0] = false);
        return new BooleanNode(runtime(), () -> {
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

    /**
     * Flips output on each rising edge of the input, starting false —
     * the classic "press to toggle the intake" wiring:
     * {@code button.toggle()} (the edge detection is built in, so feed
     * it the raw button, not {@code risingEdge()}).
     */
    public BooleanNode toggle() {
        return toggle(false);
    }

    /** Like {@link #toggle()}, starting at {@code initial}. Reset returns to it. */
    public BooleanNode toggle(boolean initial) {
        boolean[] state = {initial};
        boolean[] previous = {false};
        runtime().registerReset(() -> {
            state[0] = initial;
            previous[0] = false;
        });
        return new BooleanNode(runtime(), () -> {
            boolean current = getAsBoolean();
            if (current && !previous[0]) {
                state[0] = !state[0];
            }
            previous[0] = current;
            return state[0];
        });
    }

    public BooleanNode subscribeBoolean(Consumer<Boolean> consumer) {
        Checks.nonNull(consumer, "subscribeBoolean consumer");
        subscribe(consumer);
        return this;
    }

    @Override
    public BooleanNode onChange(Consumer<Boolean> consumer) {
        subscribe(consumer);
        return this;
    }
}
