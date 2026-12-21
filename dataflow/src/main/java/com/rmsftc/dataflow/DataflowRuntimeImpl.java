package com.rmsftc.dataflow;

import com.rmsftc.utils.logger.Logger;
import com.rmsftc.dataflow.logging.LogType;


import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import com.rmsftc.dataflow.inspect.DataflowSnapshot;

/**
 * Default {@link DataflowRuntime}: pull-based, memoized per tick.
 * Nodes belong to the runtime they were created with (the shared static
 * {@link Dataflow} runtime unless a factory overload takes a runtime);
 * derived nodes inherit their parent's runtime.
 */
public final class DataflowRuntimeImpl implements DataflowRuntime {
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
            try {
                node.evaluateSubscription();
            } catch (RuntimeException e) {
                Logger.error(LogType.DATAFLOW, "dataflow", "subscribed node "
                        + (node.name() != null ? "'" + node.name() + "' "
                                : "(unnamed) ")
                        + "threw on tick " + tickId + ": " + e);
                throw e;
            }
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
        Logger.info(LogType.DATAFLOW, "dataflow", "reset " + resetters.size()
                + " stateful nodes, " + subscribed.size()
                + " subscriptions, " + named.size() + " named nodes");
        RuntimeException failure = null;
        try {
            for (Runnable resetter : new ArrayList<>(resetters)) {
                try {
                    resetter.run();
                } catch (RuntimeException e) {
                    // Every resetter runs; failures beyond the first are
                    // logged here since only the first is rethrown.
                    Logger.error(LogType.DATAFLOW, "dataflow", "resetter threw during reset: " + e);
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
            for (Node<?> existing : named) {
                if (node.name() != null
                        && node.name().equals(existing.name())) {
                    Logger.warn(LogType.DATAFLOW, "dataflow", "duplicate node name '"
                            + node.name() + "': dump() keeps only one"
                            + " value per name");
                    break;
                }
            }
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

    @Override
    public DataflowSnapshot snapshot() {
        List<DataflowSnapshot.NodeValueSnapshot> values = new ArrayList<>();
        for (Node<?> node : new ArrayList<>(named)) {
            String name = node.name() == null ? "<unnamed>" : node.name();
            try {
                Object value = node.get();
                values.add(new DataflowSnapshot.NodeValueSnapshot(name,
                        value == null ? "null" : String.valueOf(value),
                        value == null ? null : value.getClass().getSimpleName()));
            } catch (Throwable t) {
                values.add(new DataflowSnapshot.NodeValueSnapshot(name,
                        "<error: " + t.getClass().getSimpleName() + ">", null));
            }
        }
        values.sort((a, b) -> a.getName().compareTo(b.getName()));
        return new DataflowSnapshot(tickId, values,
                subscribed.size(), named.size(), resetters.size());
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
