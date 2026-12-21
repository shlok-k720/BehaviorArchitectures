package com.rmsftc.dataflow;

import java.util.Map;

/**
 * Static facade over the shared {@link DataflowRuntime} instance
 * ({@link DataflowRuntime#getInstance()}). Call {@link #tick()}
 * once per loop: it advances the tick counter (invalidating every node's
 * memoized value) and evaluates subscribed nodes, firing their consumers
 * when values change.
 *
 * <p>Evaluation is pull-based: reading a node computes it and everything
 * it depends on, at most once per tick. There is no graph to register and
 * no ordering to get wrong — dependencies pull themselves in order.
 *
 * <p>Every node created without an explicit runtime belongs to this
 * shared runtime. For isolation (tests, a second graph), create a
 * {@link DataflowRuntimeImpl} and pass it to a factory overload, e.g.
 * {@code Nodes.doubleSource(runtime, supplier)}; nodes derived from it
 * stay on that runtime, and ticking/resetting one runtime never touches
 * the other's graph.
 */
public final class Dataflow {
    private static DataflowRuntime RUNTIME = new DataflowRuntimeImpl();

    private Dataflow() {
    }

    /** The shared runtime behind this facade; same as {@link DataflowRuntime#getInstance()}. */
    public static DataflowRuntime runtime() {
        return RUNTIME;
    }

    /** Replaces the shared runtime (install before building any nodes). */
    public static void setInstance(DataflowRuntime runtime) {
        if (runtime == null) throw new NullPointerException("runtime");
        RUNTIME = runtime;
    }

    public static long tickId() {
        return RUNTIME.tickId();
    }

    public static void tick() {
        RUNTIME.tick();
    }

    /** Registers a stateful node's reset on the shared runtime, run by {@link #reset()}. */
    public static void registerReset(Runnable resetter) {
        RUNTIME.registerReset(resetter);
    }

    /**
     * End-of-run teardown of the shared graph: resets every stateful node
     * (PID integrals, filters, debounces), then clears the subscription,
     * named-node, and resetter registries so nothing is retained or ticked
     * after the OpMode stops. Build a fresh graph for the next run; do not
     * call this after building a graph you still want to tick.
     * ArchitecturalOpMode's {@code invalidateAll()} calls this for you.
     */
    public static void reset() {
        RUNTIME.reset();
    }

    /** Every named node's current value, for telemetry/logging. */
    public static Map<String, Object> dump() {
        return RUNTIME.dump();
    }
}
