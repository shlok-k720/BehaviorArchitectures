package com.rmsftc.dataflow;

import com.rmsftc.dataflow.logging.Log;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Default {@link IDataflowRuntime}: pull-based, memoized per tick. */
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
        resetters.add(resetter);
    }

    @Override
    public void reset() {
        Log.log("dataflow", "reset " + resetters.size() + " stateful nodes");
        for (Runnable resetter : resetters) {
            resetter.run();
        }
    }

    @Override
    public Map<String, Object> dump() {
        Map<String, Object> values = new LinkedHashMap<>();
        for (Node<?> node : named) {
            values.put(node.name(), node.get());
        }
        return values;
    }

    void registerNamed(Node<?> node) {
        if (!named.contains(node)) {
            named.add(node);
        }
    }

    void registerSubscription(Node<?> node) {
        if (!subscribed.contains(node)) {
            subscribed.add(node);
        }
    }
}
