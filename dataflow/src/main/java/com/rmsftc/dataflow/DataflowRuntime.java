package com.rmsftc.dataflow;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import com.rmsftc.dataflow.inspect.DataflowSnapshot;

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

    /**
     * A read-only snapshot of this runtime right now: tick count and every
     * named node's current value. Never ticks anything, so it is safe to
     * call from a dashboard thread. Only nodes named with
     * {@code .named("...")} appear. The default builds from
     * {@link #dump()}; {@link DataflowRuntimeImpl} overrides it to read
     * each node separately (one throwing node does not hide the rest) and
     * to report registry sizes.
     */
    default DataflowSnapshot snapshot() {
        List<DataflowSnapshot.NodeValueSnapshot> values = new ArrayList<>();
        Map<String, Object> dumped;
        try {
            dumped = dump();
        } catch (Throwable t) {
            values.add(new DataflowSnapshot.NodeValueSnapshot(
                    "<dump failed>", "<error: " + t.getClass().getSimpleName() + ">", null));
            return new DataflowSnapshot(tickId(), values, -1, -1, -1);
        }
        List<String> names = new ArrayList<>(dumped.keySet());
        Collections.sort(names);
        for (String name : names) {
            Object value = dumped.get(name);
            values.add(new DataflowSnapshot.NodeValueSnapshot(name,
                    value == null ? "null" : String.valueOf(value),
                    value == null ? null : value.getClass().getSimpleName()));
        }
        return new DataflowSnapshot(tickId(), values, -1, values.size(), -1);
    }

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
