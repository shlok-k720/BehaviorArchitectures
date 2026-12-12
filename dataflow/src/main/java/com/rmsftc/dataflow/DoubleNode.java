package com.rmsftc.dataflow;

import java.util.function.DoubleBinaryOperator;
import java.util.function.DoubleConsumer;
import java.util.function.DoubleSupplier;
import java.util.function.DoubleUnaryOperator;
import java.util.ArrayDeque;

/** A {@link Node} of double, with primitive operators so call sites stay clean. */
public class DoubleNode extends Node<Double> {
    @Override
    public DoubleNode named(String name) {
        super.named(name);
        return this;
    }

    private final DoubleSupplier compute;

    private DoubleNode(DoubleSupplier compute) {
        this.compute = compute;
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

    public static DoubleNode constant(double value) {
        return new DoubleNode(() -> value);
    }

    public DoubleNode mapDouble(DoubleUnaryOperator function) {
        return new DoubleNode(() -> function.applyAsDouble(getAsDouble()));
    }

    public static DoubleNode combineDouble(DoubleNode a, DoubleNode b, DoubleBinaryOperator function) {
        return new DoubleNode(() -> function.applyAsDouble(a.getAsDouble(), b.getAsDouble()));
    }

    public DoubleNode plus(DoubleNode other) {
        return DoubleNode.combineDouble(this, other, Double::sum);
    }

    public DoubleNode minus(DoubleNode other) {
        return DoubleNode.combineDouble(this, other, (a, b) -> a - b);
    }

    public DoubleNode times(double factor) {
        return mapDouble((DoubleUnaryOperator) v -> v * factor);
    }

    public DoubleNode clamp(double min, double max) {
        return mapDouble((DoubleUnaryOperator) v -> Math.max(min, Math.min(max, v)));
    }

    public BooleanNode greaterThan(double threshold) {
        return BooleanNode.source(() -> getAsDouble() > threshold);
    }

    public BooleanNode lessThan(double threshold) {
        return BooleanNode.source(() -> getAsDouble() < threshold);
    }

    /** True while this value is within {@code tolerance} of {@code target}. */
    /** True while this value is within {@code tolerance} of {@code target}'s current value. */
    public BooleanNode within(DoubleNode target, double tolerance) {
        return BooleanNode.source(
                () -> Math.abs(getAsDouble() - target.getAsDouble()) <= tolerance);
    }

    public BooleanNode within(double target, double tolerance) {
        return BooleanNode.source(() -> Math.abs(getAsDouble() - target) <= tolerance);
    }

    /** Exponential smoothing: output moves {@code alpha} of the way to input each tick. */
    public DoubleNode lowPass(double alpha) {
        double[] state = {Double.NaN};
        Dataflow.registerReset(() -> state[0] = Double.NaN);
        return new DoubleNode(() -> {
            double input = getAsDouble();
            state[0] = Double.isNaN(state[0]) ? input : state[0] + alpha * (input - state[0]);
            return state[0];
        });
    }

    /** Limits how fast the output can change, in units per second. */
    public DoubleNode rateLimit(double maxPerSecond) {
        double[] state = {Double.NaN};
        long[] lastMs = {-1};
        Dataflow.registerReset(() -> {
            state[0] = Double.NaN;
            lastMs[0] = -1;
        });
        return new DoubleNode(() -> {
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
     */
    public DoubleNode pid(DoubleNode measurement, double kP, double kI, double kD) {
        DoubleNode setpoint = this;
        double[] integral = {0};
        double[] previousError = {Double.NaN};
        long[] lastMs = {-1};
        Dataflow.registerReset(() -> {
            integral[0] = 0;
            previousError[0] = Double.NaN;
            lastMs[0] = -1;
        });
        return new DoubleNode(() -> {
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

    /** Average of the last {@code window} ticks. */
    public DoubleNode movingAverage(int window) {
        ArrayDeque<Double> samples = new ArrayDeque<>();
        Dataflow.registerReset(samples::clear);
        return new DoubleNode(() -> {
            samples.addLast(getAsDouble());
            while (samples.size() > window) samples.removeFirst();
            double sum = 0;
            for (double sample : samples) sum += sample;
            return sum / samples.size();
        });
    }

    /** Holds the last value while {@code hold} is true; follows input otherwise. */
    public DoubleNode hold(BooleanNode hold) {
        double[] held = {Double.NaN};
        Dataflow.registerReset(() -> held[0] = Double.NaN);
        return new DoubleNode(() -> {
            if (!hold.getAsBoolean() || Double.isNaN(held[0])) {
                held[0] = getAsDouble();
            }
            return held[0];
        });
    }

    public DoubleNode subscribeDouble(DoubleConsumer consumer) {
        subscribe(consumer::accept);
        return this;
    }
}
