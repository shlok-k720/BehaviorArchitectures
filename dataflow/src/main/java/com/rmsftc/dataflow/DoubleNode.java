package com.rmsftc.dataflow;

import java.util.ArrayDeque;
import java.util.function.Consumer;
import java.util.function.DoubleBinaryOperator;
import java.util.function.DoubleConsumer;
import java.util.function.DoubleSupplier;
import java.util.function.DoubleUnaryOperator;

/**
 * A {@link Node} of double, with primitive operators so call sites stay
 * clean. Arithmetic comes in node and scalar forms, so feedforward and
 * unit conversions read as math:
 *
 * <pre>
 * DoubleNode power = Nodes.doubleSource(() -&gt; motor.getPower());
 * DoubleNode scaled = power.plus(0.1).div(TICKS_PER_REV).clamp(-1, 1);
 * </pre>
 *
 * Arguments are checked when the graph is built: an inverted
 * {@code clamp(5, 1)}, a negative window, or a null node throws
 * immediately, naming the values and the fix.
 */
public class DoubleNode extends Node<Double> {
    @Override
    public DoubleNode named(String name) {
        super.named(name);
        return this;
    }

    private final DoubleSupplier compute;

    private DoubleNode(DoubleSupplier compute) {
        this(Dataflow.runtime(), compute);
    }

    private DoubleNode(IDataflowRuntime runtime, DoubleSupplier compute) {
        super(runtime);
        this.compute = Checks.nonNull(compute, "supplier");
    }

    @Override
    protected Double compute() {
        return compute.getAsDouble();
    }

    public double getAsDouble() {
        return get();
    }

    public static DoubleNode source(DoubleSupplier supplier) {
        return new DoubleNode(supplier);
    }

    /** A source node on {@code runtime}; derived nodes stay on it. */
    public static DoubleNode source(IDataflowRuntime runtime, DoubleSupplier supplier) {
        return new DoubleNode(runtime, supplier);
    }

    public static DoubleNode constant(double value) {
        return new DoubleNode(() -> value);
    }

    /** A constant node on {@code runtime}. */
    public static DoubleNode constant(IDataflowRuntime runtime, double value) {
        return new DoubleNode(runtime, () -> value);
    }

    public DoubleNode mapDouble(DoubleUnaryOperator function) {
        Checks.nonNull(function, "mapDouble function");
        return new DoubleNode(runtime(), () -> function.applyAsDouble(getAsDouble()));
    }

    public static DoubleNode combineDouble(DoubleNode a, DoubleNode b, DoubleBinaryOperator function) {
        Checks.nonNull(a, "first node");
        Checks.nonNull(b, "second node");
        Checks.nonNull(function, "combineDouble function");
        a.requireSameRuntime(b);
        return new DoubleNode(a.runtime(), () -> function.applyAsDouble(a.getAsDouble(), b.getAsDouble()));
    }

    // ---- arithmetic: node forms ----

    public DoubleNode plus(DoubleNode other) {
        return DoubleNode.combineDouble(this, other, Double::sum);
    }

    public DoubleNode minus(DoubleNode other) {
        return DoubleNode.combineDouble(this, other, (a, b) -> a - b);
    }

    public DoubleNode times(DoubleNode other) {
        return DoubleNode.combineDouble(this, other, (a, b) -> a * b);
    }

    /** This divided by {@code other}; a zero divisor yields Infinity/NaN, as in plain Java. */
    public DoubleNode div(DoubleNode other) {
        return DoubleNode.combineDouble(this, other, (a, b) -> a / b);
    }

    /** Remainder of this divided by {@code other} (Java {@code %}). */
    public DoubleNode remainder(DoubleNode other) {
        return DoubleNode.combineDouble(this, other, (a, b) -> a % b);
    }

    public DoubleNode min(DoubleNode other) {
        return DoubleNode.combineDouble(this, other, Math::min);
    }

    public DoubleNode max(DoubleNode other) {
        return DoubleNode.combineDouble(this, other, Math::max);
    }

    // ---- arithmetic: scalar forms ----

    /** This plus a constant: {@code power.plus(0.1)} (feedforward). */
    public DoubleNode plus(double scalar) {
        Checks.notNaN(scalar, "plus scalar");
        return mapDouble(v -> v + scalar);
    }

    /** This minus a constant. */
    public DoubleNode minus(double scalar) {
        Checks.notNaN(scalar, "minus scalar");
        return mapDouble(v -> v - scalar);
    }

    public DoubleNode times(double factor) {
        Checks.notNaN(factor, "times factor");
        return mapDouble(v -> v * factor);
    }

    /**
     * This divided by a constant: {@code ticks.div(TICKS_PER_REV)}.
     * A zero divisor is rejected here (it can only be a bug — the
     * result would be Infinity or NaN every tick); use
     * {@link #div(DoubleNode)} if the divisor genuinely changes.
     */
    public DoubleNode div(double divisor) {
        if (divisor == 0 || Double.isNaN(divisor)) {
            throw new IllegalArgumentException(
                    "div divisor must be a non-zero number, was " + divisor
                            + "; check the constant, or use div(DoubleNode) "
                            + "if the divisor changes at runtime");
        }
        return mapDouble(v -> v / divisor);
    }

    /** Remainder of this divided by a constant (Java {@code %}). */
    public DoubleNode remainder(double divisor) {
        if (divisor == 0 || Double.isNaN(divisor)) {
            throw new IllegalArgumentException(
                    "remainder divisor must be a non-zero number, was " + divisor);
        }
        return mapDouble(v -> v % divisor);
    }

    public DoubleNode min(double cap) {
        Checks.notNaN(cap, "min cap");
        return mapDouble(v -> Math.min(v, cap));
    }

    public DoubleNode max(double floor) {
        Checks.notNaN(floor, "max floor");
        return mapDouble(v -> Math.max(v, floor));
    }

    public DoubleNode negate() {
        return mapDouble(v -> -v);
    }

    public DoubleNode abs() {
        return mapDouble(Math::abs);
    }

    /**
     * Limits the value to {@code [min, max]}. {@code min} must be
     * {@code <= max}: {@code clamp(5, 1)} throws naming both values
     * instead of silently pinning the output.
     */
    public DoubleNode clamp(double min, double max) {
        Checks.finite(min, "clamp min");
        Checks.finite(max, "clamp max");
        if (min > max) {
            throw new IllegalArgumentException(
                    "clamp min (" + min + ") must be <= max (" + max
                            + "); swap them: clamp(" + max + ", " + min + ")");
        }
        return mapDouble(v -> Math.max(min, Math.min(max, v)));
    }

    // ---- comparisons ----

    public BooleanNode greaterThan(double threshold) {
        Checks.notNaN(threshold, "greaterThan threshold");
        return BooleanNode.source(runtime(), () -> getAsDouble() > threshold);
    }

    public BooleanNode greaterThanOrEqual(double threshold) {
        Checks.notNaN(threshold, "greaterThanOrEqual threshold");
        return BooleanNode.source(runtime(), () -> getAsDouble() >= threshold);
    }

    public BooleanNode lessThan(double threshold) {
        Checks.notNaN(threshold, "lessThan threshold");
        return BooleanNode.source(runtime(), () -> getAsDouble() < threshold);
    }

    public BooleanNode lessThanOrEqual(double threshold) {
        Checks.notNaN(threshold, "lessThanOrEqual threshold");
        return BooleanNode.source(runtime(), () -> getAsDouble() <= threshold);
    }

    /** True while this value is within {@code tolerance} of {@code target}'s current value. */
    public BooleanNode within(DoubleNode target, double tolerance) {
        Checks.nonNull(target, "within target node");
        Checks.nonNegative(tolerance, "within tolerance");
        requireSameRuntime(target);
        return BooleanNode.source(runtime(),
                () -> Math.abs(getAsDouble() - target.getAsDouble()) <= tolerance);
    }

    /** True while this value is within {@code tolerance} of {@code target}. */
    public BooleanNode within(double target, double tolerance) {
        Checks.notNaN(target, "within target");
        Checks.nonNegative(tolerance, "within tolerance");
        return BooleanNode.source(runtime(), () -> Math.abs(getAsDouble() - target) <= tolerance);
    }

    // ---- stateful operators ----

    /**
     * Exponential smoothing: output moves {@code alpha} of the way to
     * input each tick. {@code alpha} must be in {@code (0, 1]}:
     * 1 passes the input through, small values smooth heavily.
     */
    public DoubleNode lowPass(double alpha) {
        if (!(alpha > 0 && alpha <= 1)) {
            throw new IllegalArgumentException(
                    "lowPass alpha must be in (0, 1], was " + alpha
                            + "; use e.g. 0.3 for smoothing or 1.0 for pass-through");
        }
        double[] state = {Double.NaN};
        runtime().registerReset(() -> state[0] = Double.NaN);
        return new DoubleNode(runtime(), () -> {
            double input = getAsDouble();
            state[0] = Double.isNaN(state[0]) ? input : state[0] + alpha * (input - state[0]);
            return state[0];
        });
    }

    /** Limits how fast the output can change, in units per second. Must be {@code >= 0}. */
    public DoubleNode rateLimit(double maxPerSecond) {
        Checks.nonNegative(maxPerSecond, "rateLimit maxPerSecond");
        double[] state = {Double.NaN};
        long[] lastMs = {-1};
        runtime().registerReset(() -> {
            state[0] = Double.NaN;
            lastMs[0] = -1;
        });
        return new DoubleNode(runtime(), () -> {
            double input = getAsDouble();
            long now = System.currentTimeMillis();
            if (Double.isNaN(state[0])) {
                state[0] = input;
            } else {
                double dt = (now - lastMs[0]) / 1000.0;
                double maxDelta = maxPerSecond * dt;
                state[0] += Math.max(-maxDelta, Math.min(maxDelta, input - state[0]));
            }
            lastMs[0] = now;
            return state[0];
        });
    }

    /**
     * PID output driving {@code measurement} toward this node's value
     * (the setpoint). Feedforward is added separately with {@link #plus}.
     * Gains must be finite numbers.
     */
    public DoubleNode pid(DoubleNode measurement, double kP, double kI, double kD) {
        Checks.nonNull(measurement, "pid measurement node");
        Checks.finite(kP, "pid kP");
        Checks.finite(kI, "pid kI");
        Checks.finite(kD, "pid kD");
        requireSameRuntime(measurement);
        DoubleNode setpoint = this;
        double[] integral = {0};
        double[] previousError = {Double.NaN};
        long[] lastMs = {-1};
        runtime().registerReset(() -> {
            integral[0] = 0;
            previousError[0] = Double.NaN;
            lastMs[0] = -1;
        });
        return new DoubleNode(runtime(), () -> {
            double error = setpoint.getAsDouble() - measurement.getAsDouble();
            long now = System.currentTimeMillis();
            double dt = lastMs[0] < 0 ? 0.02 : (now - lastMs[0]) / 1000.0;
            lastMs[0] = now;
            integral[0] += error * dt;
            double derivative = Double.isNaN(previousError[0]) || dt == 0
                    ? 0 : (error - previousError[0]) / dt;
            previousError[0] = error;
            return kP * error + kI * integral[0] + kD * derivative;
        });
    }

    /** Average of the last {@code window} ticks. {@code window} must be {@code >= 1}. */
    public DoubleNode movingAverage(int window) {
        Checks.atLeast(window, 1, "movingAverage window");
        ArrayDeque<Double> samples = new ArrayDeque<>();
        runtime().registerReset(samples::clear);
        return new DoubleNode(runtime(), () -> {
            samples.addLast(getAsDouble());
            while (samples.size() > window) samples.removeFirst();
            double sum = 0;
            for (double sample : samples) sum += sample;
            return sum / samples.size();
        });
    }

    /**
     * Change since the previous tick (0 on the first tick after build
     * or reset). For velocity-from-position style signals.
     */
    public DoubleNode delta() {
        double[] previous = {Double.NaN};
        runtime().registerReset(() -> previous[0] = Double.NaN);
        return new DoubleNode(runtime(), () -> {
            double input = getAsDouble();
            double change = Double.isNaN(previous[0]) ? 0 : input - previous[0];
            previous[0] = input;
            return change;
        });
    }

    /** Holds the last value while {@code hold} is true; follows input otherwise. */
    public DoubleNode hold(BooleanNode hold) {
        Checks.nonNull(hold, "hold condition node");
        requireSameRuntime(hold);
        double[] held = {Double.NaN};
        runtime().registerReset(() -> held[0] = Double.NaN);
        return new DoubleNode(runtime(), () -> {
            if (!hold.getAsBoolean() || Double.isNaN(held[0])) {
                held[0] = getAsDouble();
            }
            return held[0];
        });
    }

    public DoubleNode subscribeDouble(DoubleConsumer consumer) {
        Checks.nonNull(consumer, "subscribeDouble consumer");
        subscribe(consumer::accept);
        return this;
    }

    @Override
    public DoubleNode onChange(Consumer<Double> consumer) {
        subscribe(consumer);
        return this;
    }
}
