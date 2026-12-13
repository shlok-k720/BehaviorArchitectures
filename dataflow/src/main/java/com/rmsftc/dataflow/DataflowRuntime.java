package com.rmsftc.dataflow;

import com.rmsftc.dataflow.logging.Log;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Default {@link IDataflowRuntime}: pull-based, memoized per tick.
 * Nodes belong to the runtime they were created with (the shared static
 * {@link Dataflow} runtime unless a factory overload takes a runtime);
 * derived nodes inherit their parent's runtime.
 */
public final class DataflowRuntime implements IDataflowRuntime {
    private long tickId = 0;
    private final List<Node<?>> subscribed = new ArrayList<>();
    private final List<Runnable> resetters = new ArrayList<>();
    private final List<Node<?>> named = new ArrayList<>();

    @Override
    public long tickId() {
        return tickId;
    }

    @Override
    public void tick() {
        tickId++;
        for (Node<?> node : new ArrayList<>(subscribed)) {
            node.evaluateSubscription();
        }
    }

    @Override
    public void registerReset(Runnable resetter) {
        resetters.add(Objects.requireNonNull(resetter, "resetter"));
    }

    /**
     * Runs every resetter, then clears all three registries
     * (resetters, subscriptions, named nodes) even if a resetter throws,
     * so a stopped graph retains nothing and is never ticked again.
     * Every resetter runs; the first exception (if any) is rethrown after.
     * The tick counter is deliberately not rewound: nodes memoize by tick
     * id, and rewinding could make a stale memoized value look current.
     */
    @Override
    public void reset() {
        Log.log("dataflow", "reset " + resetters.size() + " stateful nodes");
        RuntimeException failure = null;
        try {
            for (Runnable resetter : new ArrayList<>(resetters)) {
                try {
                    resetter.run();
                } catch (RuntimeException e) {
                    if (failure == null) {
                        failure = e;
                    }
                }
            }
        } finally {
            resetters.clear();
            for (Node<?> node : subscribed) {
                node.clearSubscriptionState();
            }
            subscribed.clear();
            named.clear();
        }
        if (failure != null) {
            throw failure;
        }
    }

    @Override
    public Map<String, Object> dump() {
        Map<String, Object> values = new LinkedHashMap<>();
        for (Node<?> node : new ArrayList<>(named)) {
            values.put(node.name(), node.get());
        }
        return values;
    }

    @Override
    public void registerNamed(Node<?> node) {
        Objects.requireNonNull(node, "node");
        if (!named.contains(node)) {
            named.add(node);
        }
    }

    @Override
    public void registerSubscription(Node<?> node) {
        Objects.requireNonNull(node, "node");
        if (!subscribed.contains(node)) {
            subscribed.add(node);
        }
    }

    // Registry sizes, for leak tests in this package.
    int subscribedCount() {
        return subscribed.size();
    }

    int namedCount() {
        return named.size();
    }

    int resetterCount() {
        return resetters.size();
    }
}
