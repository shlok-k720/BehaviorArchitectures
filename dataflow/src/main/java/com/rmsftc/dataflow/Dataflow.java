package com.rmsftc.dataflow;

import java.util.ArrayList;
import java.util.List;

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

    static void registerSubscription(Node<?> node) {
        if (!subscribed.contains(node)) {
            subscribed.add(node);
        }
    }
}
