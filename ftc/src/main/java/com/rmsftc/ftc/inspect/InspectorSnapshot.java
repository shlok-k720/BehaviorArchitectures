package com.rmsftc.ftc.inspect;

import com.rmsftc.actors.inspect.ActorSystemSnapshot;
import com.rmsftc.bttree.inspect.NodeSnapshot;
import com.rmsftc.dataflow.inspect.DataflowSnapshot;
import com.rmsftc.fsm.inspect.StateMachineSnapshot;
import com.rmsftc.goap.inspect.GoapSnapshot;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Everything the inspector saw at one moment, across all architectures.
 * Sections you did not register are null/empty. A section that threw
 * while being read (for example a scheduler mid-tick on the OpMode
 * thread) is null/empty too, with the reason in {@link #getErrors()} —
 * one broken section never hides the rest, and the next snapshot usually
 * succeeds.
 *
 * <p>Plain copy: reading it never ticks, schedules, or changes anything.
 * {@link InspectorJson} turns it into the JSON the dashboard page polls.
 */
public final class InspectorSnapshot {

    /** A named snapshot: state machines, trees, and agents have no names of their own. */
    public static final class Named<T> {
        private final String name;
        private final T snapshot;

        public Named(String name, T snapshot) {
            this.name = name;
            this.snapshot = snapshot;
        }

        public String getName() {
            return name;
        }

        public T getSnapshot() {
            return snapshot;
        }

        @Override
        public String toString() {
            return name + ": " + snapshot;
        }
    }

    /** One custom value registered with {@link Inspector#watchValue}. */
    public static final class ValueSnapshot {
        private final String name;
        private final String value;
        private final String type;

        public ValueSnapshot(String name, String value, String type) {
            this.name = name;
            this.value = value;
            this.type = type;
        }

        public String getName() {
            return name;
        }

        /** Value as text ({@code "null"} for a null value). */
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

    private final long timestampMs;
    private final com.rmsftc.cmd1.inspect.SchedulerSnapshot cmd1;
    private final com.rmsftc.cmd2.inspect.SchedulerSnapshot cmd2;
    private final List<BlackboardSnapshot> blackboards;
    private final List<Named<StateMachineSnapshot>> machines;
    private final List<Named<NodeSnapshot>> trees;
    private final List<Named<GoapSnapshot>> agents;
    private final ActorSystemSnapshot actors;
    private final DataflowSnapshot dataflow;
    private final List<ValueSnapshot> values;
    private final Map<String, String> errors;

    public InspectorSnapshot(long timestampMs,
                             com.rmsftc.cmd1.inspect.SchedulerSnapshot cmd1,
                             com.rmsftc.cmd2.inspect.SchedulerSnapshot cmd2,
                             List<BlackboardSnapshot> blackboards,
                             List<Named<StateMachineSnapshot>> machines,
                             List<Named<NodeSnapshot>> trees,
                             List<Named<GoapSnapshot>> agents,
                             ActorSystemSnapshot actors,
                             DataflowSnapshot dataflow,
                             List<ValueSnapshot> values,
                             Map<String, String> errors) {
        this.timestampMs = timestampMs;
        this.cmd1 = cmd1;
        this.cmd2 = cmd2;
        this.blackboards = freeze(blackboards);
        this.machines = freeze(machines);
        this.trees = freeze(trees);
        this.agents = freeze(agents);
        this.actors = actors;
        this.dataflow = dataflow;
        this.values = freeze(values);
        this.errors = Collections.unmodifiableMap(new LinkedHashMap<>(errors));
    }

    private static <T> List<T> freeze(List<T> list) {
        return Collections.unmodifiableList(new ArrayList<>(list));
    }

    /** Wall-clock time the snapshot was taken, for "how stale is this" checks. */
    public long getTimestampMs() {
        return timestampMs;
    }

    /** cmd1 scheduler, or null when no cmd1 scheduler is registered. */
    public com.rmsftc.cmd1.inspect.SchedulerSnapshot getCmd1() {
        return cmd1;
    }

    /** cmd2 stream scheduler, or null when none is registered. */
    public com.rmsftc.cmd2.inspect.SchedulerSnapshot getCmd2() {
        return cmd2;
    }

    public List<BlackboardSnapshot> getBlackboards() {
        return blackboards;
    }

    public List<Named<StateMachineSnapshot>> getMachines() {
        return machines;
    }

    public List<Named<NodeSnapshot>> getTrees() {
        return trees;
    }

    public List<Named<GoapSnapshot>> getAgents() {
        return agents;
    }

    /** Actor system, or null when none is registered. */
    public ActorSystemSnapshot getActors() {
        return actors;
    }

    /** Dataflow runtime, or null when none is registered. */
    public DataflowSnapshot getDataflow() {
        return dataflow;
    }

    public List<ValueSnapshot> getValues() {
        return values;
    }

    /** Section name to failure reason, for sections that could not be read. */
    public Map<String, String> getErrors() {
        return errors;
    }

    @Override
    public String toString() {
        return "Inspector[cmd1=" + cmd1 + ", cmd2=" + cmd2
                + ", machines=" + machines.size() + ", trees=" + trees.size()
                + ", agents=" + agents.size() + ", actors=" + actors
                + ", dataflow=" + dataflow + ", errors=" + errors + "]";
    }
}
