package com.rmsftc.ftc.inspect;

import com.rmsftc.actors.inspect.ActorSnapshot;
import com.rmsftc.actors.inspect.ActorSystemSnapshot;
import com.rmsftc.bttree.inspect.NodeSnapshot;
import com.rmsftc.dataflow.inspect.DataflowSnapshot;
import com.rmsftc.fsm.inspect.StateMachineSnapshot;
import com.rmsftc.goap.inspect.GoapSnapshot;
import com.rmsftc.utils.ftc.dashboard.Json;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Turns an {@link InspectorSnapshot} into JSON for the dashboard page (or
 * your own tooling). Rendering is separate from snapshotting on purpose:
 * snapshots are typed objects you can assert on in tests without sockets,
 * and this class is the only place that knows the wire shape.
 *
 * <p>Shape: one object with {@code timestampMs} and one key per section
 * ({@code cmd1}, {@code cmd2}, {@code blackboards}, {@code machines},
 * {@code trees}, {@code agents}, {@code actors}, {@code dataflow},
 * {@code values}, {@code errors}). Unregistered sections are
 * {@code null} or empty lists, never missing keys, so a reader can rely
 * on every key being present. Numbers that can be NaN (GOAP costs) are
 * emitted as {@code null}, since JSON has no NaN.
 */
public final class InspectorJson {

    private InspectorJson() {
    }

    /** The snapshot as a JSON string. */
    public static String toJson(InspectorSnapshot snapshot) {
        return Json.stringify(toMap(snapshot));
    }

    /** The snapshot as nested maps/lists, for callers with their own JSON writer. */
    public static Map<String, Object> toMap(InspectorSnapshot snapshot) {
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("timestampMs", snapshot.getTimestampMs());
        root.put("cmd1", snapshot.getCmd1() == null ? null : cmd1Map(snapshot.getCmd1()));
        root.put("cmd2", snapshot.getCmd2() == null ? null : cmd2Map(snapshot.getCmd2()));

        List<Object> blackboards = new ArrayList<>();
        for (BlackboardSnapshot board : snapshot.getBlackboards()) {
            Map<String, Object> map = new LinkedHashMap<>();
            map.put("name", board.getName());
            List<Object> entries = new ArrayList<>();
            for (BlackboardSnapshot.Entry entry : board.getEntries()) {
                Map<String, Object> e = new LinkedHashMap<>();
                e.put("key", entry.getKey());
                e.put("present", entry.isPresent());
                e.put("value", entry.getValue());
                e.put("type", entry.getType());
                entries.add(e);
            }
            map.put("entries", entries);
            blackboards.add(map);
        }
        root.put("blackboards", blackboards);

        List<Object> machines = new ArrayList<>();
        for (InspectorSnapshot.Named<StateMachineSnapshot> named : snapshot.getMachines()) {
            machines.add(namedMap(named.getName(), machineMap(named.getSnapshot())));
        }
        root.put("machines", machines);

        List<Object> trees = new ArrayList<>();
        for (InspectorSnapshot.Named<NodeSnapshot> named : snapshot.getTrees()) {
            trees.add(namedMap(named.getName(), nodeMap(named.getSnapshot())));
        }
        root.put("trees", trees);

        List<Object> agents = new ArrayList<>();
        for (InspectorSnapshot.Named<GoapSnapshot> named : snapshot.getAgents()) {
            agents.add(namedMap(named.getName(), goapMap(named.getSnapshot())));
        }
        root.put("agents", agents);

        root.put("actors", snapshot.getActors() == null ? null : actorsMap(snapshot.getActors()));
        root.put("dataflow",
                snapshot.getDataflow() == null ? null : dataflowMap(snapshot.getDataflow()));

        List<Object> values = new ArrayList<>();
        for (InspectorSnapshot.ValueSnapshot value : snapshot.getValues()) {
            Map<String, Object> map = new LinkedHashMap<>();
            map.put("name", value.getName());
            map.put("value", value.getValue());
            map.put("type", value.getType());
            values.add(map);
        }
        root.put("values", values);
        root.put("errors", new LinkedHashMap<String, Object>(snapshot.getErrors()));
        return root;
    }

    private static Map<String, Object> namedMap(String name, Map<String, Object> body) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("name", name);
        map.putAll(body);
        return map;
    }

    private static Map<String, Object> cmd1Map(
            com.rmsftc.cmd1.inspect.SchedulerSnapshot snapshot) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("schedulerType", snapshot.getSchedulerType());
        map.put("running", cmd1Commands(snapshot.getRunning()));
        map.put("queued", cmd1Commands(snapshot.getQueued()));
        map.put("suspended", cmd1Commands(snapshot.getSuspended()));
        map.put("requirements", requirements(snapshot.getRequirements()));
        map.put("conflicts", requirements(snapshot.getConflicts()));
        return map;
    }

    private static List<Object> cmd1Commands(
            List<com.rmsftc.cmd1.inspect.CommandSnapshot> commands) {
        List<Object> out = new ArrayList<>();
        for (com.rmsftc.cmd1.inspect.CommandSnapshot command : commands) {
            Map<String, Object> map = new LinkedHashMap<>();
            map.put("name", command.getName());
            map.put("type", command.getType());
            map.put("state", command.getState().name());
            map.put("priority", command.getPriority());
            map.put("requirements", new ArrayList<Object>(command.getRequirements()));
            map.put("interruptionBehavior", command.getInterruptionBehavior().name());
            map.put("conflictBehavior", command.getConflictBehavior().name());
            map.put("blockedBehavior", command.getBlockedBehavior().name());
            map.put("runsWhenDisabled", command.getRunsWhenDisabled());
            out.add(map);
        }
        return out;
    }

    private static List<Object> requirements(
            List<com.rmsftc.cmd1.inspect.RequirementSnapshot> requirements) {
        List<Object> out = new ArrayList<>();
        for (com.rmsftc.cmd1.inspect.RequirementSnapshot requirement : requirements) {
            Map<String, Object> map = new LinkedHashMap<>();
            map.put("token", requirement.getToken());
            map.put("holder", requirement.getHolder());
            map.put("waiters", new ArrayList<Object>(requirement.getWaiters()));
            map.put("conflict", requirement.isConflict());
            out.add(map);
        }
        return out;
    }

    private static Map<String, Object> cmd2Map(
            com.rmsftc.cmd2.inspect.SchedulerSnapshot snapshot) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("schedulerType", snapshot.getSchedulerType());
        map.put("running", cmd2Commands(snapshot.getRunning()));
        map.put("queued", cmd2Commands(snapshot.getQueued()));
        map.put("suspended", cmd2Commands(snapshot.getSuspended()));
        List<Object> requirements = new ArrayList<>();
        for (com.rmsftc.cmd2.inspect.RequirementSnapshot requirement
                : snapshot.getRequirements()) {
            requirements.add(cmd2Requirement(requirement));
        }
        map.put("requirements", requirements);
        List<Object> conflicts = new ArrayList<>();
        for (com.rmsftc.cmd2.inspect.RequirementSnapshot requirement
                : snapshot.getConflicts()) {
            conflicts.add(cmd2Requirement(requirement));
        }
        map.put("conflicts", conflicts);
        List<Object> subsystems = new ArrayList<>();
        for (com.rmsftc.cmd2.inspect.SubsystemSnapshot subsystem : snapshot.getSubsystems()) {
            Map<String, Object> s = new LinkedHashMap<>();
            s.put("name", subsystem.getName());
            s.put("defaultCommand", subsystem.getDefaultCommand());
            subsystems.add(s);
        }
        map.put("subsystems", subsystems);
        map.put("finishedCount", snapshot.getFinishedCount());
        return map;
    }

    private static Map<String, Object> cmd2Requirement(
            com.rmsftc.cmd2.inspect.RequirementSnapshot requirement) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("token", requirement.getToken());
        map.put("holder", requirement.getHolder());
        map.put("waiters", new ArrayList<Object>(requirement.getWaiters()));
        map.put("conflict", requirement.isConflict());
        return map;
    }

    private static List<Object> cmd2Commands(
            List<com.rmsftc.cmd2.inspect.CommandSnapshot> commands) {
        List<Object> out = new ArrayList<>();
        for (com.rmsftc.cmd2.inspect.CommandSnapshot command : commands) {
            Map<String, Object> map = new LinkedHashMap<>();
            map.put("name", command.getName());
            map.put("type", command.getType());
            map.put("lifecycle", command.getLifecycle().name());
            map.put("priority", command.getPriority());
            map.put("requirements", new ArrayList<Object>(command.getRequirements()));
            map.put("interruptionBehavior", command.getInterruptionBehavior().name());
            map.put("conflictBehavior", command.getConflictBehavior().name());
            map.put("blockedBehavior", command.getBlockedBehavior().name());
            map.put("stream", command.isStream());
            map.put("value", command.getValue());
            out.add(map);
        }
        return out;
    }

    private static Map<String, Object> machineMap(StateMachineSnapshot snapshot) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("running", snapshot.isRunning());
        map.put("finished", snapshot.isFinished());
        map.put("currentState", snapshot.getCurrentState());
        map.put("currentIndex", snapshot.getCurrentIndex());
        map.put("pendingState", snapshot.getPendingState());
        map.put("pendingAdvance", snapshot.isPendingAdvance());
        List<Object> cases = new ArrayList<>();
        for (StateMachineSnapshot.CaseSnapshot c : snapshot.getCases()) {
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("state", c.getState());
            entry.put("type", c.getType());
            entry.put("current", c.isCurrent());
            cases.add(entry);
        }
        map.put("cases", cases);
        return map;
    }

    private static Map<String, Object> nodeMap(NodeSnapshot node) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("name", node.getName());
        map.put("type", node.getType());
        map.put("status", node.getStatus() == null ? null : node.getStatus().name());
        List<Object> children = new ArrayList<>();
        for (NodeSnapshot child : node.getChildren()) {
            children.add(nodeMap(child));
        }
        map.put("children", children);
        return map;
    }

    private static Map<String, Object> goapMap(GoapSnapshot snapshot) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("goalName", snapshot.getGoalName());
        map.put("goalPriority", number(snapshot.getGoalPriority()));
        map.put("goalFacts", facts(snapshot.getGoalFacts()));
        map.put("goalReached", snapshot.isGoalReached());
        map.put("currentAction", snapshot.getCurrentAction());
        List<Object> plan = new ArrayList<>();
        for (GoapSnapshot.ActionSnapshot action : snapshot.getPlan()) {
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("name", action.getName());
            entry.put("cost", number(action.getCost()));
            entry.put("current", action.isCurrent());
            plan.add(entry);
        }
        map.put("plan", plan);
        map.put("replans", snapshot.getReplans());
        map.put("planStatus", snapshot.getPlanStatus());
        map.put("planExplanation", snapshot.getPlanExplanation());
        map.put("planTotalCost", number(snapshot.getPlanTotalCost()));
        map.put("missingFacts", facts(snapshot.getMissingFacts()));
        map.put("ticksUntilReplan", snapshot.getTicksUntilReplan());
        map.put("worldFacts", facts(snapshot.getWorldFacts()));
        return map;
    }

    private static List<Object> facts(List<GoapSnapshot.FactSnapshot> facts) {
        List<Object> out = new ArrayList<>();
        for (GoapSnapshot.FactSnapshot fact : facts) {
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("fact", fact.getFact());
            entry.put("value", fact.getValue());
            out.add(entry);
        }
        return out;
    }

    private static Map<String, Object> actorsMap(ActorSystemSnapshot snapshot) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("messageBudget", snapshot.getMessageBudget());
        List<Object> actors = new ArrayList<>();
        for (ActorSnapshot actor : snapshot.getActors()) {
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("name", actor.getName());
            entry.put("type", actor.getType());
            entry.put("stopped", actor.isStopped());
            entry.put("pendingMessages", actor.getPendingMessages());
            entry.put("stashedMessages", actor.getStashedMessages());
            entry.put("messagesProcessed", actor.getMessagesProcessed());
            entry.put("failures", actor.getFailures());
            entry.put("mailboxType", actor.getMailboxType());
            entry.put("supervisionStrategy", actor.getSupervisionStrategy());
            entry.put("behaviorDepth", actor.getBehaviorDepth());
            entry.put("timerCount", actor.getTimerCount());
            entry.put("children", new ArrayList<Object>(actor.getChildren()));
            entry.put("supervisor", actor.isSupervisor());
            entry.put("supervisedChildren",
                    new ArrayList<Object>(actor.getSupervisedChildren()));
            entry.put("restarts", actor.getRestarts());
            entry.put("autoRestart", actor.isAutoRestart());
            actors.add(entry);
        }
        map.put("actors", actors);
        List<Object> deadLetters = new ArrayList<>();
        for (ActorSystemSnapshot.DeadLetterSnapshot letter : snapshot.getDeadLetters()) {
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("recipient", letter.getRecipient());
            entry.put("message", letter.getMessage());
            entry.put("reason", letter.getReason());
            entry.put("timestampMs", letter.getTimestampMs());
            deadLetters.add(entry);
        }
        map.put("deadLetters", deadLetters);
        return map;
    }

    private static Map<String, Object> dataflowMap(DataflowSnapshot snapshot) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("tickId", snapshot.getTickId());
        List<Object> values = new ArrayList<>();
        for (DataflowSnapshot.NodeValueSnapshot value : snapshot.getValues()) {
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("name", value.getName());
            entry.put("value", value.getValue());
            entry.put("type", value.getType());
            values.add(entry);
        }
        map.put("values", values);
        map.put("subscribedCount", snapshot.getSubscribedCount());
        map.put("namedCount", snapshot.getNamedCount());
        map.put("resetterCount", snapshot.getResetterCount());
        return map;
    }

    /** JSON has no NaN/Infinity; emit null instead. */
    private static Object number(double value) {
        return Double.isNaN(value) || Double.isInfinite(value) ? null : value;
    }
}
