package com.rmsftc.dataflow;

import java.util.ArrayList;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The dataflow clock. Call {@link #tick()} once per loop: it advances the
 * tick counter (invalidating every node's memoized value) and evaluates
 * subscribed nodes, firing their consumers when values change.
 *
 * <p>Evaluation is pull-based: reading a node computes it and everything
 * it depends on, at most once per tick. There is no graph to register and
 * no ordering to get wrong — dependencies pull themselves in order.
 */
public final class Dataflow {
    private static long tickId = 0;
    private static final List<Node<?>> subscribed = new ArrayList<>();
    private static final List<Runnable> resetters = new ArrayList<>();
    private static final List<Node<?>> named = new ArrayList<>();

    private Dataflow() {
    }

    public static long tickId() {
        return tickId;
    }

    public static void tick() {
        tickId++;
        for (Node<?> node : new ArrayList<>(subscribed)) {
            node.evaluateSubscription();
        }
    }

    /** Registers a stateful node's reset, run by {@link #reset()}. */
    public static void registerReset(Runnable resetter) {
        resetters.add(resetter);
    }

    /**
     * Resets every stateful node (PID integrals, filters, debounces).
     * Call at OpMode init so state never carries between runs.
     */
    public static void reset() {
        for (Runnable resetter : resetters) {
            resetter.run();
        }
    }

    static void registerNamed(Node<?> node) {
        if (!named.contains(node)) {
            named.add(node);
        }
    }

    /** Every named node's current value, for telemetry/logging. */
    public static Map<String, Object> dump() {
        Map<String, Object> values = new LinkedHashMap<>();
        for (Node<?> node : named) {
            values.put(node.name(), node.get());
        }
        return values;
    }

    static void registerSubscription(Node<?> node) {
        if (!subscribed.contains(node)) {
            subscribed.add(node);
        }
    }
}
