package com.rmsftc.dataflow;

import java.util.Map;

/**
 * A dataflow runtime instance: the clock, subscriptions, resets, and named
 * nodes for one graph. Prefer the shared instance from
 * {@link #getInstance()} (the static {@link Dataflow} facade delegates
 * to it); create your own {@link DataflowRuntimeImpl} only for isolation
 * (tests, separate graphs) and pass it to a node factory, e.g.
 * {@code Nodes.doubleSource(runtime, supplier)}. Every node derived from
 * that node (map, lowPass, and, ...) stays on the same runtime; combining
 * nodes from two different runtimes throws {@link IllegalArgumentException}.
 *
 * <p>Custom implementations must advance {@link #tickId()} on every
 * {@link #tick()} (nodes memoize per tick id) and must implement
 * {@link #registerNamed(Node)} / {@link #registerSubscription(Node)} if
 * their nodes use {@code named(...)} / {@code subscribe(...)} — the
 * defaults throw. {@link DataflowRuntimeImpl} is the ready-made implementation.
 */
public interface DataflowRuntime {
    /**
     * The shared runtime behind the {@link Dataflow} facade — the same
     * instance as {@link Dataflow#runtime()}. Prefer this over
     * {@code new DataflowRuntimeImpl()} unless you need an isolated graph.
     */
    static DataflowRuntime getInstance() {
        return Dataflow.runtime();
    }

    /** Replaces the shared runtime behind {@link Dataflow} (install before building nodes). */
    static void setInstance(DataflowRuntime runtime) {
        Dataflow.setInstance(runtime);
    }

    long tickId();

    /** Advances the clock and evaluates subscribed nodes. Once per loop. */
    void tick();

    /** Registers a stateful node's reset, run by {@link #reset()}. */
    void registerReset(Runnable resetter);

    /**
     * End-of-run teardown: runs every registered resetter, then clears the
     * resetter, subscription, and named-node registries so nothing from
     * this graph is retained (or ticked) after the OpMode stops. The graph
     * is dead afterward — build a fresh graph for the next run instead of
     * reusing these nodes. Call it at stop (ArchitecturalOpMode's
     * {@code invalidateAll()} already does for the shared runtime), not
     * after building a graph you still want to tick.
     */
    void reset();

    /** Every named node's current value, for telemetry/logging. */
    Map<String, Object> dump();

    /** Registers a named node for {@link #dump()}. Called by {@code Node.named(...)}. */
    default void registerNamed(Node<?> node) {
        throw new UnsupportedOperationException(
                "this DataflowRuntime does not support named nodes; use DataflowRuntimeImpl");
    }

    /** Registers a subscribed node for {@link #tick()}. Called by {@code Node.subscribe(...)}. */
    default void registerSubscription(Node<?> node) {
        throw new UnsupportedOperationException(
                "this DataflowRuntime does not support subscriptions; use DataflowRuntimeImpl");
    }
}
