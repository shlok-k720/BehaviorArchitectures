package com.rmsftc.dataflow;

import java.util.Map;

/**
 * Static facade over a shared {@link DataflowRuntime}. Call {@link #tick()}
 * once per loop: it advances the tick counter (invalidating every node's
 * memoized value) and evaluates subscribed nodes, firing their consumers
 * when values change.
 *
 * <p>Evaluation is pull-based: reading a node computes it and everything
 * it depends on, at most once per tick. There is no graph to register and
 * no ordering to get wrong — dependencies pull themselves in order.
 *
 * <p>For isolation, use a {@link DataflowRuntime} instance directly.
 */
public final class Dataflow {
    private static final DataflowRuntime RUNTIME = new DataflowRuntime();

    private Dataflow() {
    }

    /** The shared runtime behind this facade. */
    public static IDataflowRuntime runtime() {
        return RUNTIME;
    }

    public static long tickId() {
        return RUNTIME.tickId();
    }

    public static void tick() {
        RUNTIME.tick();
    }

    /** Registers a stateful node's reset, run by {@link #reset()}. */
    public static void registerReset(Runnable resetter) {
        RUNTIME.registerReset(resetter);
    }

    /**
     * Resets every stateful node (PID integrals, filters, debounces).
     * Call at OpMode init so state never carries between runs.
     */
    public static void reset() {
        RUNTIME.reset();
    }

    /** Every named node's current value, for telemetry/logging. */
    public static Map<String, Object> dump() {
        return RUNTIME.dump();
    }

    static void registerNamed(Node<?> node) {
        RUNTIME.registerNamed(node);
    }

    static void registerSubscription(Node<?> node) {
        RUNTIME.registerSubscription(node);
    }
}
