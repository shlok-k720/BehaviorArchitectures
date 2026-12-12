package com.rmsftc.cmd2.scheduler;

import com.rmsftc.cmd2.behavior.BlockedBehavior;
import com.rmsftc.cmd2.behavior.CommandLifecycle;
import com.rmsftc.cmd2.behavior.ConflictBehavior;
import com.rmsftc.cmd2.behavior.EndCondition;
import com.rmsftc.cmd2.behavior.InterruptionBehavior;
import com.rmsftc.cmd2.behavior.ScheduleResult;
import com.rmsftc.cmd2.command.Command;
import com.rmsftc.cmd2.command.CommandBase;
import com.rmsftc.cmd2.priority.Priority;
import com.rmsftc.cmd2.requirements.Subsystem;
import com.rmsftc.cmd2.requirements.Token;
import com.rmsftc.cmd2.trigger.Trigger;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import com.rmsftc.cmd2.frp.Streams;
import com.rmsftc.cmd2.logging.Log;
import java.util.Collections;
import java.util.HashSet;
import java.util.stream.Collectors;

public class StreamScheduler implements Scheduler {

    private final List<StreamEntry> entries = new ArrayList<>();
    private final List<Trigger> triggers = new ArrayList<>();
    private final Set<Subsystem> subsystems = new HashSet<>();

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
        for (Token token : command.getRequirements()) {
            if (token instanceof Subsystem) {
                subsystems.add((Subsystem) token);
            }
        }
        if (entryFor(command) != null) return ScheduleResult.ALREADY_RUNNING;
        if (conflictsFor(command).isEmpty()) {
            entries.add(new StreamEntry(command, CommandLifecycle.RUNNING));
            return ScheduleResult.SCHEDULED;
        }

        Set<Command> conflicts = conflictsFor(command);
        if (conflicts.stream().anyMatch(c->c.getInterruptionBehavior()== InterruptionBehavior.CANCEL_INCOMING)) return ScheduleResult.REJECTED;
        if (conflicts.stream().anyMatch(c->c.priority().compareTo(command.priority())>0)) {
           if (command.getBlockedBehavior() == BlockedBehavior.QUEUE) { entries.add(new StreamEntry(command, CommandLifecycle.QUEUED)); return ScheduleResult.QUEUED; }
           if (command.getBlockedBehavior() == BlockedBehavior.CANCEL) return ScheduleResult.REJECTED;
        }

        for (Command c : conflicts) {
            switch (command.getConflictBehavior()) {
                case OVERRIDE:
                    switch (c.getInterruptionBehavior()) {
                        case CANCEL_SELF:
                            finish(entryFor(c), EndCondition.INTERRUPTED);
                            break;
                        case SUSPEND_SELF:
                            entryFor(c).lifecycle = CommandLifecycle.SUSPENDED;
                            c.end(EndCondition.SUSPENDED);
                            break;
                    }
                    break;
                case CANCEL:
                    return ScheduleResult.REJECTED;
                case QUEUE:
                    entries.add(new StreamEntry(command, CommandLifecycle.QUEUED));
                    return ScheduleResult.QUEUED;
            }
        }
        entries.add(new StreamEntry(command, CommandLifecycle.RUNNING));
        return ScheduleResult.SCHEDULED;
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
            cancel(entry.command);
        }
    }

    @Override
    public void execute() {
        Streams.tick();
        for (Trigger trigger : new ArrayList<>(triggers)) {
            trigger.poll();
        }
        for (Subsystem subsystem : subsystems) {
            subsystem.periodic();
        }
        queueDefaultCommands();
        entries.stream().filter(entry -> entry.lifecycle == CommandLifecycle.QUEUED || entry.lifecycle == CommandLifecycle.SUSPENDED).filter(c->conflictsFor(c.command).isEmpty()).forEach(c->c.lifecycle=CommandLifecycle.RUNNING);
        for (StreamEntry entry: new ArrayList<>(entries)) {
            if (entry.lifecycle != CommandLifecycle.RUNNING) continue;
            if (!entries.contains(entry)) continue;
            if (!entry.initialized) {
                entry.command.initialize();
                entry.initialized = true;
            }
            boolean finished = entry.command.execute();
            if ((finished || entry.command.done()) && entries.contains(entry)) {
                finish(entry, EndCondition.NATURALLY);
            }
        }
    }

    @Override
    public CommandLifecycle getLifecycle(Command command) {
        StreamEntry entry = entryFor(command);
        return entry != null ? entry.lifecycle : CommandLifecycle.FINISHED;
    }

    private void queueDefaultCommands() {
        for (Subsystem subsystem : subsystems) {
            Command defaultCommand = subsystem.getDefaultCommand();
            if (defaultCommand == null || entryFor(defaultCommand) != null) continue;
            boolean busy = entries.stream()
                    .anyMatch(entry -> entry.command.getRequirements().contains(subsystem));
            if (!busy) {
                schedule(defaultCommand);
            }
        }
    }

    private StreamEntry entryFor(Command command) {
        for (StreamEntry e : entries) {
            if (e.command == command) return e;
        }
        return null;
    }

    private Set<Command> conflictsFor(Command command) {
        return entries.stream().filter(
                commandEntry -> commandEntry.command != command && commandEntry.command.getRequirements().stream().anyMatch(
                        token -> command.getRequirements().contains(token)
                )
        ).filter(entry -> entry.lifecycle==CommandLifecycle.RUNNING).map(commandEntry -> commandEntry.command).collect(Collectors.toSet());
    }

    private void finish(StreamEntry entry, EndCondition endCondition) {
        Log.log("cmd2", entry.command.getName() + " ended " + endCondition);
        entries.remove(entry);
        if (entry.lifecycle==CommandLifecycle.QUEUED) return;
        entry.command.end(endCondition);
    }


    public Command ownerOf(Token token) {
        return entries.stream()
                .filter(entry -> entry.lifecycle == CommandLifecycle.RUNNING)
                .filter(entry -> entry.command.getRequirements().contains(token))
                .findFirst()
                .map(entry -> entry.command)
                .orElse(null);
    }
}
