package com.rmsftc.cmd2.scheduler;

import com.rmsftc.utils.logger.Logger;
import com.rmsftc.cmd2.logging.LogType;
import com.rmsftc.cmd2.behavior.BlockedBehavior;
import com.rmsftc.cmd2.behavior.CommandLifecycle;
import com.rmsftc.cmd2.behavior.ConflictBehavior;
import com.rmsftc.cmd2.behavior.EndCondition;
import com.rmsftc.cmd2.behavior.InterruptionBehavior;
import com.rmsftc.cmd2.behavior.ScheduleResult;
import com.rmsftc.cmd2.command.Command;
import com.rmsftc.cmd2.frp.Streams;
import com.rmsftc.cmd2.logging.Fault;
import com.rmsftc.cmd2.logging.Faults;
import com.rmsftc.cmd2.requirements.Subsystem;
import com.rmsftc.cmd2.requirements.Token;
import com.rmsftc.cmd2.trigger.Trigger;
import com.rmsftc.cmd2.inspect.SchedulerSnapshot;
import com.rmsftc.cmd2.inspect.SubsystemSnapshot;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * The cmd2 scheduler. One tick ({@link #execute}) polls triggers, runs
 * subsystem periodics, starts default commands, promotes queued/suspended
 * commands whose requirements are free, then ticks every running command
 * once. A command finishes when its {@code execute()} returns true; the
 * scheduler does not also poll {@code done()}.
 */
public class StreamScheduler implements Scheduler {

    private final List<StreamEntry> entries = new ArrayList<>();
    private final List<Trigger> triggers = new ArrayList<>();
    private final Set<Subsystem> subsystems = new HashSet<>();
    /** Commands that were scheduled and have ended; weak so they can be GC'd. */
    private final Set<Command> finished =
            Collections.newSetFromMap(new WeakHashMap<Command, Boolean>());

    @Override
    public void addTrigger(Trigger trigger) {
        triggers.add(trigger);
    }

    @Override
    public void registerSubsystem(Subsystem subsystem) {
        subsystems.add(subsystem);
    }

    /** Subsystems discovered so far from scheduled commands' requirements. */
    public Set<Subsystem> getSubsystems() {
        return Collections.unmodifiableSet(subsystems);
    }

    @Override
    public ScheduleResult schedule(Command command) {
        ComposedStreams.requireSchedulable(command);
        if (entryFor(command) != null) {
            Logger.warn(LogType.CMD2, "cmd2", command.getName()
                    + " rejected: already running");
            Faults.raise(Fault.COMMAND_REJECTED,
                    command.getName() + " rejected: already running");
            return ScheduleResult.ALREADY_RUNNING;
        }

        List<Command> conflicts = conflictsFor(command);
        if (conflicts.isEmpty()) {
            accept(command, CommandLifecycle.RUNNING);
            return ScheduleResult.SCHEDULED;
        }

        // Decide the outcome from the whole conflict set before mutating
        // anything: a rejected or queued command must leave every holder
        // untouched, and an override must apply to all holders or none.
        for (Command holder : conflicts) {
            if (holder.getInterruptionBehavior() == InterruptionBehavior.CANCEL_INCOMING) {
                Logger.warn(LogType.CMD2, "cmd2", command.getName() + " rejected: "
                        + holder.getName() + " cannot be interrupted");
                Faults.raise(Fault.COMMAND_REJECTED, command.getName()
                        + " rejected: " + holder.getName()
                        + " cannot be interrupted");
                return ScheduleResult.REJECTED;
            }
        }
        boolean blockedByPriority = false;
        for (Command holder : conflicts) {
            if (holder.priority().compareTo(command.priority()) > 0) {
                blockedByPriority = true;
                break;
            }
        }
        if (blockedByPriority) {
            if (command.getBlockedBehavior() == BlockedBehavior.QUEUE) {
                accept(command, CommandLifecycle.QUEUED);
                return ScheduleResult.QUEUED;
            }
            Logger.warn(LogType.CMD2, "cmd2", command.getName()
                    + " rejected: blocked by higher-priority "
                    + names(conflicts));
            Faults.raise(Fault.COMMAND_REJECTED, command.getName()
                    + " rejected: blocked by higher-priority "
                    + names(conflicts));
            return ScheduleResult.REJECTED;
        }
        if (command.getConflictBehavior() == ConflictBehavior.CANCEL) {
            Logger.warn(LogType.CMD2, "cmd2", command.getName()
                    + " rejected: conflict with " + names(conflicts)
                    + " and conflict behavior is CANCEL");
            Faults.raise(Fault.COMMAND_REJECTED, command.getName()
                    + " rejected: conflict with " + names(conflicts)
                    + " and conflict behavior is CANCEL");
            return ScheduleResult.REJECTED;
        }
        if (command.getConflictBehavior() == ConflictBehavior.QUEUE) {
            accept(command, CommandLifecycle.QUEUED);
            return ScheduleResult.QUEUED;
        }

        // OVERRIDE, and every holder is CANCEL_SELF or SUSPEND_SELF.
        for (Command holder : conflicts) {
            StreamEntry holderEntry = entryFor(holder);
            if (holderEntry == null) continue;
            if (holder.getInterruptionBehavior() == InterruptionBehavior.SUSPEND_SELF) {
                holderEntry.lifecycle = CommandLifecycle.SUSPENDED;
                holderEntry.resuming = false;
                Logger.info(LogType.CMD2, "cmd2", holder.getName() + " suspended by "
                        + command.getName());
                holder.end(EndCondition.SUSPENDED);
            } else {
                finish(holderEntry, EndCondition.INTERRUPTED);
            }
        }
        accept(command, CommandLifecycle.RUNNING);
        return ScheduleResult.SCHEDULED;
    }

    /** Adds an accepted command and discovers its subsystems. */
    private void accept(Command command, CommandLifecycle lifecycle) {
        Faults.clear(Fault.COMMAND_REJECTED);
        Logger.info(LogType.CMD2, "cmd2", command.getName()
                + (lifecycle == CommandLifecycle.QUEUED
                        ? " queued" : " scheduled"));
        finished.remove(command);
        for (Token token : command.getRequirements()) {
            if (token instanceof Subsystem) {
                subsystems.add((Subsystem) token);
            }
        }
        entries.add(new StreamEntry(command, lifecycle));
    }

    @Override
    public void cancel(Command command) {
        StreamEntry entry = entryFor(command);
        if (entry != null) {
            finish(entry, EndCondition.INTERRUPTED);
        }
    }

    @Override
    public void cancelAll() {
        for (StreamEntry entry : new ArrayList<>(entries)) {
            if (entries.contains(entry)) {
                finish(entry, EndCondition.INTERRUPTED);
            }
        }
    }

    /**
     * Cancels every scheduled command and clears triggers, registered
     * subsystems, and finished-command history, so the next OpMode starts
     * from a clean scheduler. Running commands get
     * {@code end(INTERRUPTED)}; queued commands never started and get no
     * {@code end}; suspended commands already got {@code end(SUSPENDED)}
     * and are not ended a second time.
     */
    @Override
    public void reset() {
        Logger.info(LogType.CMD2, "cmd2", "reset: " + entries.size() + " scheduled, "
                + triggers.size() + " triggers, "
                + subsystems.size() + " subsystems");
        cancelAll();
        entries.clear();
        triggers.clear();
        subsystems.clear();
        finished.clear();
    }

    @Override
    public void execute() {
        Streams.tick();
        for (Trigger trigger : new ArrayList<>(triggers)) {
            try {
                trigger.poll();
            } catch (RuntimeException e) {
                Logger.error(LogType.CMD2, "cmd2", "trigger poll threw: " + e);
                throw e;
            }
        }
        for (Subsystem subsystem : new ArrayList<>(subsystems)) {
            try {
                subsystem.periodic();
            } catch (RuntimeException e) {
                Logger.error(LogType.CMD2, "cmd2", subsystem.getName()
                        + " periodic threw: " + e);
                throw e;
            }
        }
        queueDefaultCommands();
        promoteWaitingCommands();
        for (StreamEntry entry : new ArrayList<>(entries)) {
            if (entry.lifecycle != CommandLifecycle.RUNNING) continue;
            if (!entries.contains(entry)) continue;
            boolean done;
            try {
                if (entry.resuming) {
                    entry.resuming = false;
                    if (entry.initialized) {
                        entry.command.resume();
                    } else {
                        // Suspended before its first tick: it never started,
                        // so initialize instead of resuming.
                        entry.command.initialize();
                        entry.initialized = true;
                    }
                } else if (!entry.initialized) {
                    entry.command.initialize();
                    entry.initialized = true;
                }
                if (!entries.contains(entry)
                        || entry.lifecycle != CommandLifecycle.RUNNING) {
                    continue;
                }
                done = entry.command.execute();
            } catch (RuntimeException e) {
                Logger.error(LogType.CMD2, "cmd2", entry.command.getName() + " threw: " + e);
                throw e;
            }
            if (done && entries.contains(entry)) {
                finish(entry, EndCondition.NATURALLY);
            }
        }
    }

    /**
     * Promotes queued/suspended commands whose requirements are free, in
     * the order they were accepted. Each promotion is visible to the next
     * check, so two waiting commands that conflict with each other never
     * both start.
     */
    private void promoteWaitingCommands() {
        for (StreamEntry entry : new ArrayList<>(entries)) {
            if (entry.lifecycle != CommandLifecycle.QUEUED
                    && entry.lifecycle != CommandLifecycle.SUSPENDED) {
                continue;
            }
            if (!conflictsFor(entry.command).isEmpty()) continue;
            entry.resuming = entry.lifecycle == CommandLifecycle.SUSPENDED;
            entry.lifecycle = CommandLifecycle.RUNNING;
            Logger.info(LogType.CMD2, "cmd2", entry.command.getName()
                    + (entry.resuming ? " resumed" : " promoted from queue"));
        }
    }

    @Override
    public CommandLifecycle getLifecycle(Command command) {
        StreamEntry entry = entryFor(command);
        if (entry != null) return entry.lifecycle;
        return finished.contains(command)
                ? CommandLifecycle.FINISHED
                : CommandLifecycle.UNKNOWN;
    }

    private void queueDefaultCommands() {
        for (Subsystem subsystem : new ArrayList<>(subsystems)) {
            Command defaultCommand = subsystem.getDefaultCommand();
            if (defaultCommand == null || entryFor(defaultCommand) != null) continue;
            boolean busy = false;
            for (StreamEntry entry : entries) {
                if (entry.command.getRequirements().contains(subsystem)) {
                    busy = true;
                    break;
                }
            }
            if (!busy) {
                schedule(defaultCommand);
            }
        }
    }

    private StreamEntry entryFor(Command command) {
        for (StreamEntry entry : entries) {
            if (entry.command == command) return entry;
        }
        return null;
    }

    /** Running commands sharing a requirement with {@code command}. */
    private List<Command> conflictsFor(Command command) {
        List<Command> conflicts = new ArrayList<>();
        for (StreamEntry entry : entries) {
            if (entry.command == command) continue;
            if (entry.lifecycle != CommandLifecycle.RUNNING) continue;
            for (Token token : entry.command.getRequirements()) {
                if (command.getRequirements().contains(token)) {
                    conflicts.add(entry.command);
                    break;
                }
            }
        }
        return conflicts;
    }

    private void finish(StreamEntry entry, EndCondition endCondition) {
        Logger.info(LogType.CMD2, "cmd2", entry.command.getName() + " ended " + endCondition);
        entries.remove(entry);
        finished.add(entry.command);
        // Queued commands never started, and suspended commands already
        // got end(SUSPENDED): neither gets an end() call here.
        if (entry.lifecycle == CommandLifecycle.QUEUED
                || entry.lifecycle == CommandLifecycle.SUSPENDED) {
            return;
        }
        try {
            entry.command.end(endCondition);
        } catch (RuntimeException e) {
            Logger.error(LogType.CMD2, "cmd2", entry.command.getName()
                    + " end(" + endCondition + ") threw: " + e);
            throw e;
        }
    }

    private static String names(List<Command> commands) {
        StringBuilder joined = new StringBuilder();
        for (Command command : commands) {
            if (joined.length() > 0) joined.append(", ");
            joined.append(command.getName());
        }
        return joined.toString();
    }

    @Override
    public SchedulerSnapshot snapshot() {
        List<Command> running = new ArrayList<>();
        List<Command> queued = new ArrayList<>();
        List<Command> suspended = new ArrayList<>();
        for (StreamEntry entry : new ArrayList<>(entries)) {
            switch (entry.lifecycle) {
                case RUNNING:
                    running.add(entry.command);
                    break;
                case QUEUED:
                    queued.add(entry.command);
                    break;
                case SUSPENDED:
                    suspended.add(entry.command);
                    break;
                default:
                    break;
            }
        }
        List<SubsystemSnapshot> subsystemSnapshots = new ArrayList<>();
        for (Subsystem subsystem : new ArrayList<>(subsystems)) {
            subsystemSnapshots.add(SubsystemSnapshot.of(subsystem));
        }
        subsystemSnapshots.sort((a, b) -> a.getName().compareTo(b.getName()));
        return SchedulerSnapshot.of("StreamScheduler", running, queued, suspended,
                subsystemSnapshots, finished.size());
    }

    /** The running command claiming {@code token}, or null if none does. */
    public Command ownerOf(Token token) {
        for (StreamEntry entry : entries) {
            if (entry.lifecycle == CommandLifecycle.RUNNING
                    && entry.command.getRequirements().contains(token)) {
                return entry.command;
            }
        }
        return null;
    }
}
