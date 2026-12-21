package com.rmsftc.ftc.inspect;

import com.rmsftc.actors.core.ActorSystem;
import com.rmsftc.bttree.BehaviorNode;
import com.rmsftc.bttree.inspect.NodeSnapshot;
import com.rmsftc.bttree.inspect.NodeSnapshotKt;
import com.rmsftc.cmd1.scheduler.QueueScheduler;
import com.rmsftc.cmd1.scheduler.SchedulerImpl;
import com.rmsftc.dataflow.DataflowRuntime;
import com.rmsftc.fsm.StateMachine;
import com.rmsftc.fsm.inspect.StateMachineSnapshot;
import com.rmsftc.goap.agent.GoapAgent;
import com.rmsftc.utils.blackboard.Blackboard;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Supplier;

/**
 * Collects live, read-only snapshots from every architecture you register
 * — cmd1 and cmd2 schedulers, blackboards, state machines, behavior
 * trees, GOAP agents, actors, dataflow — into one
 * {@link InspectorSnapshot}. {@link InspectorPage} renders that snapshot
 * as a UtilDashboard page; you can also take snapshots yourself for
 * telemetry or tests. Taking a snapshot never ticks, schedules, cancels,
 * or messages anything.
 *
 * <p>Smallest example — the shared instances, which is what an
 * {@code ArchitecturalOpMode} ticks:
 *
 * <pre>
 * Inspector inspector = Inspector.defaults()
 *         .watchBlackboard("shared", blackboard(), "pose", "hasPollen");
 * UtilDashboard.getInstance().addPage(new InspectorPage(inspector));
 * </pre>
 *
 * <p>Or register exactly what you use:
 *
 * <pre>
 * Inspector inspector = Inspector.create()
 *         .cmd1Scheduler(myScheduler)
 *         .stateMachine("intake", intakeMachine)
 *         .tree("auto", autoTree)
 *         .agent("planner", goapAgent)
 *         .watchValue("battery", () -&gt; batteryVoltage);
 * </pre>
 *
 * <p>Kotlin: the same calls work, plus the {@code inspector { ... }} DSL
 * and {@code dashboard.addInspectorPage(inspector)} extensions.
 *
 * <p>Threading: {@link #snapshot()} is meant to be called from the
 * dashboard's server thread while the OpMode loop ticks. Each section is
 * read inside its own guard: a section that throws mid-tick is reported
 * in {@link InspectorSnapshot#getErrors()} instead of failing the whole
 * snapshot. Registration methods are not thread-safe — register during
 * init, then only snapshot.
 */
public final class Inspector {

    private com.rmsftc.cmd1.scheduler.Scheduler cmd1Scheduler;
    private com.rmsftc.cmd2.scheduler.Scheduler cmd2Scheduler;
    private ActorSystem actorSystem;
    private DataflowRuntime dataflowRuntime;

    private final Map<String, StateMachine> machines = new LinkedHashMap<>();
    private final Map<String, BehaviorNode> trees = new LinkedHashMap<>();
    private final Map<String, GoapAgent> agents = new LinkedHashMap<>();
    private Supplier<List<StateMachine>> machineSupplier;
    private Supplier<List<BehaviorNode>> treeSupplier;
    private Supplier<List<GoapAgent>> agentSupplier;

    private static final class WatchedBoard {
        Blackboard board;
        final List<String> keys = new ArrayList<>();

        WatchedBoard(Blackboard board) {
            this.board = board;
        }
    }

    private final Map<String, WatchedBoard> blackboards = new LinkedHashMap<>();
    private final Map<String, Supplier<?>> values = new LinkedHashMap<>();

    private Inspector() {
    }

    /** An inspector with nothing registered yet. */
    public static Inspector create() {
        return new Inspector();
    }

    /**
     * An inspector over the shared instances: cmd1
     * {@code Scheduler.getInstance()}, cmd2 {@code Scheduler.getInstance()},
     * {@code ActorSystem.getInstance()}, and
     * {@code DataflowRuntime.getInstance()}, plus the cmd1 scheduler's
     * blackboard registered as {@code "shared"} (add watched keys with
     * {@link #watchBlackboard(String, Blackboard, String...)} or
     * {@link #watchBlackboardKey}). This is what
     * {@code ArchitecturalOpMode.inspector()} starts from, adding its
     * machines, trees, and agents.
     */
    public static Inspector defaults() {
        Inspector inspector = new Inspector();
        inspector.cmd1Scheduler(com.rmsftc.cmd1.scheduler.Scheduler.getInstance());
        inspector.cmd2Scheduler(com.rmsftc.cmd2.scheduler.Scheduler.getInstance());
        inspector.actorSystem(ActorSystem.getInstance());
        inspector.dataflowRuntime(DataflowRuntime.getInstance());
        Blackboard board = sharedBlackboard(inspector.cmd1Scheduler);
        if (board != null) {
            inspector.watchBlackboard("shared", board);
        }
        return inspector;
    }

    private static Blackboard sharedBlackboard(com.rmsftc.cmd1.scheduler.Scheduler scheduler) {
        if (scheduler instanceof SchedulerImpl) {
            return ((SchedulerImpl) scheduler).blackboard();
        }
        if (scheduler instanceof QueueScheduler) {
            return ((QueueScheduler) scheduler).blackboard();
        }
        return null;
    }

    /** Shows this cmd1 scheduler's running/queued/suspended commands and conflicts. */
    public Inspector cmd1Scheduler(com.rmsftc.cmd1.scheduler.Scheduler scheduler) {
        this.cmd1Scheduler = Objects.requireNonNull(scheduler, "scheduler");
        return this;
    }

    /** Shows this cmd2 scheduler's commands, stream values, conflicts, and subsystems. */
    public Inspector cmd2Scheduler(com.rmsftc.cmd2.scheduler.Scheduler scheduler) {
        this.cmd2Scheduler = Objects.requireNonNull(scheduler, "scheduler");
        return this;
    }

    /** Shows this actor system's actors, mailboxes, supervision, and dead letters. */
    public Inspector actorSystem(ActorSystem system) {
        this.actorSystem = Objects.requireNonNull(system, "system");
        return this;
    }

    /** Shows this dataflow runtime's named node values. Name nodes with {@code .named(...)}. */
    public Inspector dataflowRuntime(DataflowRuntime runtime) {
        this.dataflowRuntime = Objects.requireNonNull(runtime, "runtime");
        return this;
    }

    /** Shows a state machine under the given name. Registering the same name replaces it. */
    public Inspector stateMachine(String name, StateMachine machine) {
        machines.put(requireName(name), Objects.requireNonNull(machine, "machine"));
        return this;
    }

    /** Shows a behavior tree (its root) under the given name. Same name replaces. */
    public Inspector tree(String name, BehaviorNode root) {
        trees.put(requireName(name), Objects.requireNonNull(root, "root"));
        return this;
    }

    /** Shows a GOAP agent under the given name. Same name replaces. */
    public Inspector agent(String name, GoapAgent agent) {
        agents.put(requireName(name), Objects.requireNonNull(agent, "agent"));
        return this;
    }

    /**
     * Shows whatever machines the supplier returns at snapshot time, named
     * {@code machine-1}, {@code machine-2}, ... For registries that grow
     * after the inspector is built (an OpMode's machines). Fixed
     * registrations from {@link #stateMachine} are shown first.
     */
    public Inspector stateMachines(Supplier<List<StateMachine>> supplier) {
        this.machineSupplier = Objects.requireNonNull(supplier, "supplier");
        return this;
    }

    /** Like {@link #stateMachines}, for behavior trees ({@code tree-1}, ...). */
    public Inspector trees(Supplier<List<BehaviorNode>> supplier) {
        this.treeSupplier = Objects.requireNonNull(supplier, "supplier");
        return this;
    }

    /** Like {@link #stateMachines}, for GOAP agents ({@code agent-1}, ...). */
    public Inspector agents(Supplier<List<GoapAgent>> supplier) {
        this.agentSupplier = Objects.requireNonNull(supplier, "supplier");
        return this;
    }

    /**
     * Shows the given keys of a blackboard under the given name. Keys must
     * be named because FTCUtils' {@code Blackboard} cannot list its keys
     * (see {@link BlackboardSnapshot}). Calling this again for the same
     * name adds keys (duplicates are ignored); a different board under an
     * existing name replaces the board but keeps the watched keys.
     */
    public Inspector watchBlackboard(String name, Blackboard board, String... keys) {
        requireName(name);
        Objects.requireNonNull(board, "board");
        WatchedBoard watched = blackboards.get(name);
        if (watched == null) {
            watched = new WatchedBoard(board);
            blackboards.put(name, watched);
        } else {
            // Same name, new board (e.g. a custom scheduler was installed):
            // keep the watched keys, read them from the new board.
            watched.board = board;
        }
        for (String key : keys) {
            watchKey(watched, Objects.requireNonNull(key, "key"));
        }
        return this;
    }

    /** Adds one watched key to a board registered as {@code name} (see {@link #watchBlackboard}). */
    public Inspector watchBlackboardKey(String name, Blackboard board, String key) {
        return watchBlackboard(name, board, key);
    }

    /** Adds one watched enum key; shown as {@code DeclaringClass#NAME}, as stored. */
    public Inspector watchBlackboardKey(String name, Blackboard board, Enum<?> key) {
        Objects.requireNonNull(key, "key");
        return watchBlackboard(name, board,
                key.getDeclaringClass().getName() + "#" + key.name());
    }

    private static void watchKey(WatchedBoard watched, String key) {
        if (!watched.keys.contains(key)) {
            watched.keys.add(key);
        }
    }

    /**
     * Shows a custom value, read fresh on every snapshot:
     * {@code watchValue("battery", () -> voltage)}. The supplier runs on
     * the snapshot thread; keep it quick and side-effect free. A throwing
     * supplier shows {@code <error: ...>} for that value only.
     */
    public Inspector watchValue(String name, Supplier<?> supplier) {
        values.put(requireName(name), Objects.requireNonNull(supplier, "supplier"));
        return this;
    }

    private static String requireName(String name) {
        Objects.requireNonNull(name, "name");
        if (name.trim().isEmpty()) {
            throw new IllegalArgumentException("name must not be blank");
        }
        return name;
    }

    /** Takes one snapshot of everything registered. Never changes robot state. */
    public InspectorSnapshot snapshot() {
        Map<String, String> errors = new LinkedHashMap<>();

        com.rmsftc.cmd1.inspect.SchedulerSnapshot cmd1 = null;
        if (cmd1Scheduler != null) {
            try {
                cmd1 = cmd1Scheduler.snapshot();
            } catch (Throwable t) {
                errors.put("cmd1", describe(t));
            }
        }
        com.rmsftc.cmd2.inspect.SchedulerSnapshot cmd2 = null;
        if (cmd2Scheduler != null) {
            try {
                cmd2 = cmd2Scheduler.snapshot();
            } catch (Throwable t) {
                errors.put("cmd2", describe(t));
            }
        }

        List<BlackboardSnapshot> boardSnapshots = new ArrayList<>();
        for (Map.Entry<String, WatchedBoard> entry : blackboards.entrySet()) {
            try {
                boardSnapshots.add(snapshotBoard(entry.getKey(), entry.getValue()));
            } catch (Throwable t) {
                errors.put("blackboard:" + entry.getKey(), describe(t));
            }
        }

        List<InspectorSnapshot.Named<StateMachineSnapshot>> machineSnapshots = new ArrayList<>();
        for (Map.Entry<String, StateMachine> entry : machines.entrySet()) {
            addMachine(machineSnapshots, errors, entry.getKey(), entry.getValue());
        }
        if (machineSupplier != null) {
            try {
                List<StateMachine> supplied = machineSupplier.get();
                for (int i = 0; i < supplied.size(); i++) {
                    addMachine(machineSnapshots, errors, "machine-" + (i + 1), supplied.get(i));
                }
            } catch (Throwable t) {
                errors.put("machines", describe(t));
            }
        }

        List<InspectorSnapshot.Named<NodeSnapshot>> treeSnapshots = new ArrayList<>();
        for (Map.Entry<String, BehaviorNode> entry : trees.entrySet()) {
            addTree(treeSnapshots, errors, entry.getKey(), entry.getValue());
        }
        if (treeSupplier != null) {
            try {
                List<BehaviorNode> supplied = treeSupplier.get();
                for (int i = 0; i < supplied.size(); i++) {
                    addTree(treeSnapshots, errors, "tree-" + (i + 1), supplied.get(i));
                }
            } catch (Throwable t) {
                errors.put("trees", describe(t));
            }
        }

        List<InspectorSnapshot.Named<com.rmsftc.goap.inspect.GoapSnapshot>> agentSnapshots =
                new ArrayList<>();
        for (Map.Entry<String, GoapAgent> entry : agents.entrySet()) {
            addAgent(agentSnapshots, errors, entry.getKey(), entry.getValue());
        }
        if (agentSupplier != null) {
            try {
                List<GoapAgent> supplied = agentSupplier.get();
                for (int i = 0; i < supplied.size(); i++) {
                    addAgent(agentSnapshots, errors, "agent-" + (i + 1), supplied.get(i));
                }
            } catch (Throwable t) {
                errors.put("agents", describe(t));
            }
        }

        com.rmsftc.actors.inspect.ActorSystemSnapshot actors = null;
        if (actorSystem != null) {
            try {
                actors = actorSystem.snapshot();
            } catch (Throwable t) {
                errors.put("actors", describe(t));
            }
        }
        com.rmsftc.dataflow.inspect.DataflowSnapshot dataflow = null;
        if (dataflowRuntime != null) {
            try {
                dataflow = dataflowRuntime.snapshot();
            } catch (Throwable t) {
                errors.put("dataflow", describe(t));
            }
        }

        List<InspectorSnapshot.ValueSnapshot> valueSnapshots = new ArrayList<>();
        for (Map.Entry<String, Supplier<?>> entry : values.entrySet()) {
            Object value;
            try {
                value = entry.getValue().get();
            } catch (Throwable t) {
                valueSnapshots.add(new InspectorSnapshot.ValueSnapshot(entry.getKey(),
                        "<error: " + t.getClass().getSimpleName() + ">", null));
                continue;
            }
            valueSnapshots.add(new InspectorSnapshot.ValueSnapshot(entry.getKey(),
                    value == null ? "null" : safeString(value),
                    value == null ? null : value.getClass().getSimpleName()));
        }

        return new InspectorSnapshot(System.currentTimeMillis(), cmd1, cmd2,
                boardSnapshots, machineSnapshots, treeSnapshots, agentSnapshots,
                actors, dataflow, valueSnapshots, errors);
    }

    private void addMachine(
            List<InspectorSnapshot.Named<StateMachineSnapshot>> out,
            Map<String, String> errors, String name, StateMachine machine) {
        try {
            out.add(new InspectorSnapshot.Named<>(name, machine.snapshot()));
        } catch (Throwable t) {
            errors.put("machine:" + name, describe(t));
        }
    }

    private void addTree(List<InspectorSnapshot.Named<NodeSnapshot>> out,
                         Map<String, String> errors, String name, BehaviorNode root) {
        try {
            out.add(new InspectorSnapshot.Named<>(name, NodeSnapshotKt.snapshot(root)));
        } catch (Throwable t) {
            errors.put("tree:" + name, describe(t));
        }
    }

    private void addAgent(
            List<InspectorSnapshot.Named<com.rmsftc.goap.inspect.GoapSnapshot>> out,
            Map<String, String> errors, String name, GoapAgent agent) {
        try {
            out.add(new InspectorSnapshot.Named<>(name, agent.snapshot()));
        } catch (Throwable t) {
            errors.put("agent:" + name, describe(t));
        }
    }

    private BlackboardSnapshot snapshotBoard(String name, WatchedBoard watched) {
        List<BlackboardSnapshot.Entry> entries = new ArrayList<>();
        for (String key : watched.keys) {
            boolean present = watched.board.has(key);
            Object value = present ? watched.board.getIfPresent(key, Object.class) : null;
            entries.add(new BlackboardSnapshot.Entry(key, present,
                    present ? (value == null ? "null" : safeString(value)) : null,
                    value == null ? null : value.getClass().getSimpleName()));
        }
        return new BlackboardSnapshot(name, entries);
    }

    private static String safeString(Object value) {
        try {
            return String.valueOf(value);
        } catch (Throwable t) {
            return "<error: " + t.getClass().getSimpleName() + ">";
        }
    }

    private static String describe(Throwable t) {
        String message = t.getMessage();
        return t.getClass().getSimpleName() + (message == null ? "" : ": " + message);
    }
}
