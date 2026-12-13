package com.rmsftc.dataflow;

import java.util.ArrayDeque;
import java.util.function.Consumer;
import java.util.function.IntBinaryOperator;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;
import java.util.function.IntUnaryOperator;

/**
 * A {@link Node} of int, with the same operator surface as
 * {@link DoubleNode} where it makes sense for whole numbers: node and
 * scalar arithmetic, clamp, comparisons, and the {@code mapTo*} family.
 *
 * <pre>
 * IntNode ticks = Nodes.intSource(() -&gt; motor.getCurrentPosition());
 * DoubleNode revs = ticks.div(TICKS_PER_REV).toDouble();
 * BooleanNode atTarget = ticks.within(targetTicks, 10);
 * </pre>
 *
 * Division is whole-number division (truncates toward zero), as in
 * plain Java; convert with {@link #toDouble()} first for fractions.
 * Arguments are checked when the graph is built.
 */
public class IntNode extends Node<Integer> {
    @Override
    public IntNode named(String name) {
        super.named(name);
        return this;
    }

    private final IntSupplier compute;

    private IntNode(IntSupplier compute) {
        this(Dataflow.runtime(), compute);
    }

    private IntNode(IDataflowRuntime runtime, IntSupplier compute) {
        super(runtime);
        this.compute = Checks.nonNull(compute, "supplier");
    }

    @Override
    protected Integer compute() {
        return compute.getAsInt();
    }

    public int getAsInt() {
        return get();
    }

    public static IntNode source(IntSupplier supplier) {
        return new IntNode(supplier);
    }

    /** A source node on {@code runtime}; derived nodes stay on it. */
    public static IntNode source(IDataflowRuntime runtime, IntSupplier supplier) {
        return new IntNode(runtime, supplier);
    }

    public static IntNode constant(int value) {
        return new IntNode(() -> value);
    }

    /** A constant node on {@code runtime}. */
    public static IntNode constant(IDataflowRuntime runtime, int value) {
        return new IntNode(runtime, () -> value);
    }

    public IntNode mapInt(IntUnaryOperator function) {
        Checks.nonNull(function, "mapInt function");
        return new IntNode(runtime(), () -> function.applyAsInt(getAsInt()));
    }

    public static IntNode combineInt(IntNode a, IntNode b, IntBinaryOperator function) {
        Checks.nonNull(a, "first node");
        Checks.nonNull(b, "second node");
        Checks.nonNull(function, "combineInt function");
        a.requireSameRuntime(b);
        return new IntNode(a.runtime(), () -> function.applyAsInt(a.getAsInt(), b.getAsInt()));
    }

    // ---- arithmetic: node forms ----

    public IntNode plus(IntNode other) {
        return IntNode.combineInt(this, other, Integer::sum);
    }

    public IntNode minus(IntNode other) {
        return IntNode.combineInt(this, other, (a, b) -> a - b);
    }

    public IntNode times(IntNode other) {
        return IntNode.combineInt(this, other, (a, b) -> a * b);
    }

    /** Whole-number division; a zero divisor throws {@link ArithmeticException} when read. */
    public IntNode div(IntNode other) {
        return IntNode.combineInt(this, other, (a, b) -> a / b);
    }

    /** Remainder of this divided by {@code other} (Java {@code %}). */
    public IntNode remainder(IntNode other) {
        return IntNode.combineInt(this, other, (a, b) -> a % b);
    }

    public IntNode min(IntNode other) {
        return IntNode.combineInt(this, other, Math::min);
    }

    public IntNode max(IntNode other) {
        return IntNode.combineInt(this, other, Math::max);
    }

    // ---- arithmetic: scalar forms ----

    /** This plus a constant: {@code ticks.plus(OFFSET)}. */
    public IntNode plus(int scalar) {
        return mapInt(v -> v + scalar);
    }

    /** This minus a constant. */
    public IntNode minus(int scalar) {
        return mapInt(v -> v - scalar);
    }

    public IntNode times(int factor) {
        return mapInt(v -> v * factor);
    }

    /**
     * Whole-number division by a constant. A zero divisor is rejected
     * here; use {@link #div(IntNode)} if the divisor changes, or
     * {@code toDouble().div(...)} for a fractional result.
     */
    public IntNode div(int divisor) {
        if (divisor == 0) {
            throw new IllegalArgumentException(
                    "div divisor must be non-zero, was 0; check the constant, "
                            + "or use div(IntNode) if the divisor changes at runtime");
        }
        return mapInt(v -> v / divisor);
    }

    /** Remainder of this divided by a constant (Java {@code %}). */
    public IntNode remainder(int divisor) {
        if (divisor == 0) {
            throw new IllegalArgumentException(
                    "remainder divisor must be non-zero, was 0");
        }
        return mapInt(v -> v % divisor);
    }

    public IntNode min(int cap) {
        return mapInt(v -> Math.min(v, cap));
    }

    public IntNode max(int floor) {
        return mapInt(v -> Math.max(v, floor));
    }

    public IntNode negate() {
        return mapInt(v -> -v);
    }

    public IntNode abs() {
        return mapInt(Math::abs);
    }

    /**
     * Limits the value to {@code [min, max]}. {@code min} must be
     * {@code <= max}: {@code clamp(5, 1)} throws naming both values.
     */
    public IntNode clamp(int min, int max) {
        if (min > max) {
            throw new IllegalArgumentException(
                    "clamp min (" + min + ") must be <= max (" + max
                            + "); swap them: clamp(" + max + ", " + min + ")");
        }
        return mapInt(v -> Math.max(min, Math.min(max, v)));
    }

    // ---- comparisons ----

    public BooleanNode greaterThan(int threshold) {
        return BooleanNode.source(runtime(), () -> getAsInt() > threshold);
    }

    public BooleanNode greaterThanOrEqual(int threshold) {
        return BooleanNode.source(runtime(), () -> getAsInt() >= threshold);
    }

    public BooleanNode lessThan(int threshold) {
        return BooleanNode.source(runtime(), () -> getAsInt() < threshold);
    }

    public BooleanNode lessThanOrEqual(int threshold) {
        return BooleanNode.source(runtime(), () -> getAsInt() <= threshold);
    }

    /** True while this value is within {@code tolerance} of {@code target}'s current value. */
    public BooleanNode within(IntNode target, int tolerance) {
        Checks.nonNull(target, "within target node");
        Checks.nonNegative(tolerance, "within tolerance");
        requireSameRuntime(target);
        return BooleanNode.source(runtime(),
                () -> Math.abs(getAsInt() - target.getAsInt()) <= tolerance);
    }

    /** True while this value is within {@code tolerance} of {@code target}. */
    public BooleanNode within(int target, int tolerance) {
        Checks.nonNegative(tolerance, "within tolerance");
        return BooleanNode.source(runtime(),
                () -> Math.abs(getAsInt() - target) <= tolerance);
    }

    // ---- conversions and stateful operators ----

    /** This value as a {@link DoubleNode} (for fractional math, lowPass, pid, ...). */
    public DoubleNode toDouble() {
        return DoubleNode.source(runtime(), this::getAsInt);
    }

    /** This value as a {@link LongNode} (widening, lossless). */
    public LongNode toLong() {
        return LongNode.source(runtime(), this::getAsInt);
    }

    /** Average of the last {@code window} ticks, as a double. {@code window} must be {@code >= 1}. */
    public DoubleNode movingAverage(int window) {
        Checks.atLeast(window, 1, "movingAverage window");
        ArrayDeque<Integer> samples = new ArrayDeque<>();
        runtime().registerReset(samples::clear);
        return DoubleNode.source(runtime(), () -> {
            samples.addLast(getAsInt());
            while (samples.size() > window) samples.removeFirst();
            double sum = 0;
            for (int sample : samples) sum += sample;
            return sum / samples.size();
        });
    }

    /** Change since the previous tick (0 on the first tick after build or reset). */
    public IntNode delta() {
        int[] previous = {0};
        boolean[] first = {true};
        runtime().registerReset(() -> first[0] = true);
        return new IntNode(runtime(), () -> {
            int input = getAsInt();
            int change = first[0] ? 0 : input - previous[0];
            previous[0] = input;
            first[0] = false;
            return change;
        });
    }

    /** Holds the last value while {@code hold} is true; follows input otherwise. */
    public IntNode hold(BooleanNode hold) {
        Checks.nonNull(hold, "hold condition node");
        requireSameRuntime(hold);
        int[] held = {0};
        boolean[] first = {true};
        runtime().registerReset(() -> first[0] = true);
        return new IntNode(runtime(), () -> {
            if (!hold.getAsBoolean() || first[0]) {
                held[0] = getAsInt();
                first[0] = false;
            }
            return held[0];
        });
    }

    public IntNode subscribeInt(IntConsumer consumer) {
        Checks.nonNull(consumer, "subscribeInt consumer");
        subscribe(consumer::accept);
        return this;
    }

    @Override
    public IntNode onChange(Consumer<Integer> consumer) {
        subscribe(consumer);
        return this;
    }
}
