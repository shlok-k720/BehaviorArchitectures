package com.rmsftc.dataflow.inspect;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * A dataflow runtime at one moment: the tick count and every named node's
 * current value. Get one with {@code runtime.snapshot()}
 * ({@link com.rmsftc.dataflow.DataflowRuntime#snapshot()}). Only nodes you
 * named with {@code .named("...")} appear — unnamed nodes have no label to
 * show, so name the values you want to watch.
 *
 * <p>Reading a named node's value runs the same computation a tick runs
 * (nodes memoize per tick, so a snapshot inside the same tick is cheap).
 * A node whose computation throws shows {@code <error: ...>} instead of
 * failing the whole snapshot.
 */
public final class DataflowSnapshot {

    /** One named node's current value, as text. */
    public static final class NodeValueSnapshot {
        private final String name;
        private final String value;
        private final String type;

        public NodeValueSnapshot(String name, String value, String type) {
            this.name = name;
            this.value = value;
            this.type = type;
        }

        /** The name given with {@code .named("...")}. */
        public String getName() {
            return name;
        }

        /** Current value as text ({@code "null"} for a null value). */
        public String getValue() {
            return value;
        }

        /** Simple class name of the value, or null when the value is null. */
        public String getType() {
            return type;
        }

        @Override
        public String toString() {
            return name + " = " + value;
        }
    }

    private final long tickId;
    private final List<NodeValueSnapshot> values;
    private final int subscribedCount;
    private final int namedCount;
    private final int resetterCount;

    public DataflowSnapshot(long tickId, List<NodeValueSnapshot> values,
                            int subscribedCount, int namedCount, int resetterCount) {
        this.tickId = tickId;
        this.values = Collections.unmodifiableList(new ArrayList<>(values));
        this.subscribedCount = subscribedCount;
        this.namedCount = namedCount;
        this.resetterCount = resetterCount;
    }

    /** How many times the runtime has ticked. */
    public long getTickId() {
        return tickId;
    }

    /** Every named node's current value, sorted by name. */
    public List<NodeValueSnapshot> getValues() {
        return values;
    }

    /** Nodes with subscriptions (evaluated every tick), or -1 if unknown. */
    public int getSubscribedCount() {
        return subscribedCount;
    }

    /** Named nodes registered, or -1 if unknown. */
    public int getNamedCount() {
        return namedCount;
    }

    /** Stateful nodes with a registered reset, or -1 if unknown. */
    public int getResetterCount() {
        return resetterCount;
    }

    @Override
    public String toString() {
        return "Dataflow[tick=" + tickId + ", values=" + values + "]";
    }
}
