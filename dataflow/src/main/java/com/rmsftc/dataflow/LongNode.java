package com.rmsftc.dataflow;

import java.util.ArrayDeque;
import java.util.function.Consumer;
import java.util.function.LongBinaryOperator;
import java.util.function.LongConsumer;
import java.util.function.LongSupplier;
import java.util.function.LongUnaryOperator;

/**
 * A {@link Node} of long, with the same operator surface as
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
public class LongNode extends Node<Long> {
    @Override
    public LongNode named(String name) {
        super.named(name);
        return this;
    }

    private final LongSupplier compute;

    private LongNode(LongSupplier compute) {
        this(Dataflow.runtime(), compute);
    }

    private LongNode(IDataflowRuntime runtime, LongSupplier compute) {
        super(runtime);
        this.compute = Checks.nonNull(compute, "supplier");
    }

    @Override
    protected Long compute() {
        return compute.getAsLong();
    }

    public long getAsLong() {
        return get();
    }

    public static LongNode source(LongSupplier supplier) {
        return new LongNode(supplier);
    }

    /** A source node on {@code runtime}; derived nodes stay on it. */
    public static LongNode source(IDataflowRuntime runtime, LongSupplier supplier) {
        return new LongNode(runtime, supplier);
    }

    public static LongNode constant(long value) {
        return new LongNode(() -> value);
    }

    /** A constant node on {@code runtime}. */
    public static LongNode constant(IDataflowRuntime runtime, long value) {
        return new LongNode(runtime, () -> value);
    }

    public LongNode mapLong(LongUnaryOperator function) {
        Checks.nonNull(function, "mapLong function");
        return new LongNode(runtime(), () -> function.applyAsLong(getAsLong()));
    }

    public static LongNode combineLong(LongNode a, LongNode b, LongBinaryOperator function) {
        Checks.nonNull(a, "first node");
        Checks.nonNull(b, "second node");
        Checks.nonNull(function, "combineLong function");
        a.requireSameRuntime(b);
        return new LongNode(a.runtime(), () -> function.applyAsLong(a.getAsLong(), b.getAsLong()));
    }

    // ---- arithmetic: node forms ----

    public LongNode plus(LongNode other) {
        return LongNode.combineLong(this, other, Long::sum);
    }

    public LongNode minus(LongNode other) {
        return LongNode.combineLong(this, other, (a, b) -> a - b);
    }

    public LongNode times(LongNode other) {
        return LongNode.combineLong(this, other, (a, b) -> a * b);
    }

    /** Whole-number division; a zero divisor throws {@link ArithmeticException} when read. */
    public LongNode div(LongNode other) {
        return LongNode.combineLong(this, other, (a, b) -> a / b);
    }

    /** Remainder of this divided by {@code other} (Java {@code %}). */
    public LongNode remainder(LongNode other) {
        return LongNode.combineLong(this, other, (a, b) -> a % b);
    }

    public LongNode min(LongNode other) {
        return LongNode.combineLong(this, other, Math::min);
    }

    public LongNode max(LongNode other) {
        return LongNode.combineLong(this, other, Math::max);
    }

    // ---- arithmetic: scalar forms ----

    /** This plus a constant: {@code ticks.plus(OFFSET)}. */
    public LongNode plus(long scalar) {
        return mapLong(v -> v + scalar);
    }

    /** This minus a constant. */
    public LongNode minus(long scalar) {
        return mapLong(v -> v - scalar);
    }

    public LongNode times(long factor) {
        return mapLong(v -> v * factor);
    }

    /**
     * Whole-number division by a constant. A zero divisor is rejected
     * here; use {@link #div(LongNode)} if the divisor changes, or
     * {@code toDouble().div(...)} for a fractional result.
     */
    public LongNode div(long divisor) {
        if (divisor == 0) {
            throw new IllegalArgumentException(
                    "div divisor must be non-zero, was 0; check the constant, "
                            + "or use div(LongNode) if the divisor changes at runtime");
        }
        return mapLong(v -> v / divisor);
    }

    /** Remainder of this divided by a constant (Java {@code %}). */
    public LongNode remainder(long divisor) {
        if (divisor == 0) {
            throw new IllegalArgumentException(
                    "remainder divisor must be non-zero, was 0");
        }
        return mapLong(v -> v % divisor);
    }

    public LongNode min(long cap) {
        return mapLong(v -> Math.min(v, cap));
    }

    public LongNode max(long floor) {
        return mapLong(v -> Math.max(v, floor));
    }

    public LongNode negate() {
        return mapLong(v -> -v);
    }

    public LongNode abs() {
        return mapLong(Math::abs);
    }

    /**
     * Limits the value to {@code [min, max]}. {@code min} must be
     * {@code <= max}: {@code clamp(5, 1)} throws naming both values.
     */
    public LongNode clamp(long min, long max) {
        if (min > max) {
            throw new IllegalArgumentException(
                    "clamp min (" + min + ") must be <= max (" + max
                            + "); swap them: clamp(" + max + ", " + min + ")");
        }
        return mapLong(v -> Math.max(min, Math.min(max, v)));
    }

    // ---- comparisons ----

    public BooleanNode greaterThan(long threshold) {
        return BooleanNode.source(runtime(), () -> getAsLong() > threshold);
    }

    public BooleanNode greaterThanOrEqual(long threshold) {
        return BooleanNode.source(runtime(), () -> getAsLong() >= threshold);
    }

    public BooleanNode lessThan(long threshold) {
        return BooleanNode.source(runtime(), () -> getAsLong() < threshold);
    }

    public BooleanNode lessThanOrEqual(long threshold) {
        return BooleanNode.source(runtime(), () -> getAsLong() <= threshold);
    }

    /** True while this value is within {@code tolerance} of {@code target}'s current value. */
    public BooleanNode within(LongNode target, long tolerance) {
        Checks.nonNull(target, "within target node");
        Checks.nonNegative(tolerance, "within tolerance");
        requireSameRuntime(target);
        return BooleanNode.source(runtime(),
                () -> Math.abs(getAsLong() - target.getAsLong()) <= tolerance);
    }

    /** True while this value is within {@code tolerance} of {@code target}. */
    public BooleanNode within(long target, long tolerance) {
        Checks.nonNegative(tolerance, "within tolerance");
        return BooleanNode.source(runtime(),
                () -> Math.abs(getAsLong() - target) <= tolerance);
    }

    // ---- conversions and stateful operators ----

    /** This value as a {@link DoubleNode} (for fractional math, lowPass, pid, ...). */
    public DoubleNode toDouble() {
        return DoubleNode.source(runtime(), this::getAsLong);
    }

    /** This value as an {@link IntNode}; narrows with a plain cast, as in Java. */
    public IntNode toInt() {
        return IntNode.source(runtime(), () -> (int) getAsLong());
    }

    /** Average of the last {@code window} ticks, as a double. {@code window} must be {@code >= 1}. */
    public DoubleNode movingAverage(int window) {
        Checks.atLeast(window, 1, "movingAverage window");
        ArrayDeque<Long> samples = new ArrayDeque<>();
        runtime().registerReset(samples::clear);
        return DoubleNode.source(runtime(), () -> {
            samples.addLast(getAsLong());
            while (samples.size() > window) samples.removeFirst();
            double sum = 0;
            for (long sample : samples) sum += sample;
            return sum / samples.size();
        });
    }

    /** Change since the previous tick (0 on the first tick after build or reset). */
    public LongNode delta() {
        long[] previous = {0};
        boolean[] first = {true};
        runtime().registerReset(() -> first[0] = true);
        return new LongNode(runtime(), () -> {
            long input = getAsLong();
            long change = first[0] ? 0 : input - previous[0];
            previous[0] = input;
            first[0] = false;
            return change;
        });
    }

    /** Holds the last value while {@code hold} is true; follows input otherwise. */
    public LongNode hold(BooleanNode hold) {
        Checks.nonNull(hold, "hold condition node");
        requireSameRuntime(hold);
        long[] held = {0};
        boolean[] first = {true};
        runtime().registerReset(() -> first[0] = true);
        return new LongNode(runtime(), () -> {
            if (!hold.getAsBoolean() || first[0]) {
                held[0] = getAsLong();
                first[0] = false;
            }
            return held[0];
        });
    }

    public LongNode subscribeLong(LongConsumer consumer) {
        Checks.nonNull(consumer, "subscribeLong consumer");
        subscribe(consumer::accept);
        return this;
    }

    @Override
    public LongNode onChange(Consumer<Long> consumer) {
        subscribe(consumer);
        return this;
    }
}
