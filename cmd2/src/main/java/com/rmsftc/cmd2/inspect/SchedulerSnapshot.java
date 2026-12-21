package com.rmsftc.cmd2.inspect;

import com.rmsftc.cmd2.behavior.CommandLifecycle;
import com.rmsftc.cmd2.command.Command;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The whole cmd2 scheduler at one moment: running, queued, and suspended
 * commands (with stream values), who holds each requirement token, which
 * requirements are in conflict, and the registered subsystems.
 *
 * <p>Get one with {@code scheduler.snapshot()}
 * ({@link com.rmsftc.cmd2.scheduler.Scheduler#snapshot()}). A snapshot is a
 * plain copy: reading it never ticks, schedules, or cancels anything, so
 * it is safe to take from a dashboard thread and to assert on in tests:
 *
 * <pre>
 * SchedulerSnapshot snap = Scheduler.getInstance().snapshot();
 * for (CommandSnapshot command : snap.getRunning()) {
 *     System.out.println(command.getName() + " = " + command.getValue());
 * }
 * for (RequirementSnapshot conflict : snap.getConflicts()) {
 *     System.out.println(conflict.getToken() + " held by " + conflict.getHolder()
 *             + ", wanted by " + conflict.getWaiters());
 * }
 * </pre>
 */
public final class SchedulerSnapshot {
    private final String schedulerType;
    private final List<CommandSnapshot> running;
    private final List<CommandSnapshot> queued;
    private final List<CommandSnapshot> suspended;
    private final List<RequirementSnapshot> requirements;
    private final List<SubsystemSnapshot> subsystems;
    private final int finishedCount;

    public SchedulerSnapshot(String schedulerType,
                             List<CommandSnapshot> running,
                             List<CommandSnapshot> queued,
                             List<CommandSnapshot> suspended,
                             List<RequirementSnapshot> requirements,
                             List<SubsystemSnapshot> subsystems,
                             int finishedCount) {
        this.schedulerType = schedulerType;
        this.running = freeze(running);
        this.queued = freeze(queued);
        this.suspended = freeze(suspended);
        this.requirements = freeze(requirements);
        this.subsystems = freeze(subsystems);
        this.finishedCount = finishedCount;
    }

    private static <T> List<T> freeze(List<T> list) {
        return Collections.unmodifiableList(new ArrayList<>(list));
    }

    /** An empty snapshot (no commands) for a scheduler of the given type. */
    public static SchedulerSnapshot empty(String schedulerType) {
        return new SchedulerSnapshot(schedulerType,
                Collections.<CommandSnapshot>emptyList(),
                Collections.<CommandSnapshot>emptyList(),
                Collections.<CommandSnapshot>emptyList(),
                Collections.<RequirementSnapshot>emptyList(),
                Collections.<SubsystemSnapshot>emptyList(), 0);
    }

    /**
     * Builds a snapshot from the scheduler's three command lists. This is
     * what {@code StreamScheduler.snapshot()} calls; a custom
     * {@link com.rmsftc.cmd2.scheduler.Scheduler} can call it too instead of
     * assembling snapshots by hand.
     */
    public static SchedulerSnapshot of(String schedulerType,
                                       List<Command> running,
                                       List<Command> queued,
                                       List<Command> suspended,
                                       List<SubsystemSnapshot> subsystems,
                                       int finishedCount) {
        List<CommandSnapshot> runningSnap = snapshotAll(running, CommandLifecycle.RUNNING);
        List<CommandSnapshot> queuedSnap = snapshotAll(queued, CommandLifecycle.QUEUED);
        List<CommandSnapshot> suspendedSnap = snapshotAll(suspended, CommandLifecycle.SUSPENDED);

        Map<String, String> holders = new LinkedHashMap<>();
        for (CommandSnapshot command : runningSnap) {
            for (String token : command.getRequirements()) {
                holders.put(token, command.getName());
            }
        }
        Map<String, List<String>> waiters = new LinkedHashMap<>();
        List<CommandSnapshot> waiting = new ArrayList<>(queuedSnap);
        waiting.addAll(suspendedSnap);
        for (CommandSnapshot command : waiting) {
            for (String token : command.getRequirements()) {
                List<String> names = waiters.get(token);
                if (names == null) {
                    names = new ArrayList<>();
                    waiters.put(token, names);
                }
                names.add(command.getName());
            }
        }
        List<String> tokens = new ArrayList<>(holders.keySet());
        for (String token : waiters.keySet()) {
            if (!holders.containsKey(token)) tokens.add(token);
        }
        Collections.sort(tokens);
        List<RequirementSnapshot> requirements = new ArrayList<>();
        for (String token : tokens) {
            List<String> names = waiters.get(token);
            requirements.add(new RequirementSnapshot(token, holders.get(token),
                    names == null ? Collections.<String>emptyList() : names));
        }
        return new SchedulerSnapshot(schedulerType, runningSnap, queuedSnap, suspendedSnap,
                requirements, subsystems, finishedCount);
    }

    private static List<CommandSnapshot> snapshotAll(List<Command> commands,
                                                     CommandLifecycle lifecycle) {
        List<CommandSnapshot> out = new ArrayList<>(commands.size());
        for (Command command : commands) {
            out.add(CommandSnapshot.of(command, lifecycle));
        }
        return out;
    }

    /** Which scheduler this came from, e.g. {@code StreamScheduler}. */
    public String getSchedulerType() {
        return schedulerType;
    }

    /** Commands ticking now, in the order the scheduler runs them. */
    public List<CommandSnapshot> getRunning() {
        return running;
    }

    /** Commands waiting for their requirements, in queue order. */
    public List<CommandSnapshot> getQueued() {
        return queued;
    }

    /** Commands paused by a conflict, oldest first. */
    public List<CommandSnapshot> getSuspended() {
        return suspended;
    }

    /** Every token held or waited on, sorted by token name. */
    public List<RequirementSnapshot> getRequirements() {
        return requirements;
    }

    /** Requirements somebody holds while somebody else waits for them. */
    public List<RequirementSnapshot> getConflicts() {
        List<RequirementSnapshot> out = new ArrayList<>();
        for (RequirementSnapshot requirement : requirements) {
            if (requirement.isConflict()) out.add(requirement);
        }
        return Collections.unmodifiableList(out);
    }

    /** Subsystems the scheduler knows about, with their default commands. */
    public List<SubsystemSnapshot> getSubsystems() {
        return subsystems;
    }

    /**
     * How many finished commands the scheduler still remembers (the count
     * behind {@code getLifecycle(...) == FINISHED}). Names are not kept:
     * finished commands are held weakly so they can be garbage-collected.
     */
    public int getFinishedCount() {
        return finishedCount;
    }

    @Override
    public String toString() {
        return schedulerType + ": running=" + running + " queued=" + queued
                + " suspended=" + suspended + " conflicts=" + getConflicts();
    }
}
