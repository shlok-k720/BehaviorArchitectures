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

public class CommandScheduler implements Scheduler {

    private final List<CommandEntry> entries = new ArrayList<>();
    private final List<Trigger> triggers = new ArrayList<>();
    private final Set<Subsystem> subsystems = new java.util.HashSet<>();

    @Override
    public void addTrigger(Trigger trigger) {
        triggers.add(trigger);
    }

    /** Subsystems discovered so far from scheduled commands' requirements. */
    public Set<Subsystem> getSubsystems() {
        return java.util.Collections.unmodifiableSet(subsystems);
    }


    @Override
    public ScheduleResult schedule(Command command) {
        ComposedCommands.requireSchedulable(command);
        for (Token token : requirementsOf(command)) {
            if (token instanceof Subsystem) {
                subsystems.add((Subsystem) token);
            }
        }
        if (entryFor(command) != null) return ScheduleResult.ALREADY_RUNNING;
        if (conflictsFor(command).isEmpty()) {
            entries.add(new CommandEntry(command, CommandLifecycle.RUNNING));
            return ScheduleResult.SCHEDULED;
        }

        Set<Command> conflicts = conflictsFor(command);
        if (conflicts.stream().anyMatch(c->interruptionBehaviorOf(c)== InterruptionBehavior.CANCEL_INCOMING)) return ScheduleResult.REJECTED;
        if (conflicts.stream().anyMatch(c->priorityOf(c).compareTo(priorityOf(command))>0)) {
           if (blockedBehaviorOf(command) == BlockedBehavior.QUEUE) { entries.add(new CommandEntry(command, CommandLifecycle.QUEUED)); return ScheduleResult.QUEUED; }
           if (blockedBehaviorOf(command) == BlockedBehavior.CANCEL) return ScheduleResult.REJECTED;
        }

        for (Command c : conflicts) {
            switch (conflictBehaviorOf(command)) {
                case OVERRIDE:
                    switch (interruptionBehaviorOf(c)) {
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
                    entries.add(new CommandEntry(command, CommandLifecycle.QUEUED));
                    return ScheduleResult.QUEUED;
            }
        }
        entries.add(new CommandEntry(command, CommandLifecycle.RUNNING));
        return ScheduleResult.SCHEDULED;
    }

    @Override
    public void cancel(Command command) {
        CommandEntry entry = entryFor(command);
        if (entry != null) {
            finish(entry, EndCondition.INTERRUPTED);
        }
    }

    @Override
    public void cancelAll() {
        for (CommandEntry entry : new ArrayList<>(entries)) {
            cancel(entry.command);
        }
    }

    @Override
    public void execute() {
        com.rmsftc.cmd2.frp.Streams.tick();
        for (Trigger trigger : new ArrayList<>(triggers)) {
            trigger.poll();
        }
        for (Subsystem subsystem : subsystems) {
            subsystem.periodic();
        }
        queueDefaultCommands();
        entries.stream().filter(entry -> entry.lifecycle == CommandLifecycle.QUEUED || entry.lifecycle == CommandLifecycle.SUSPENDED).filter(c->conflictsFor(c.command).isEmpty()).forEach(c->c.lifecycle=CommandLifecycle.RUNNING);
        for (CommandEntry entry: new ArrayList<>(entries)) {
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
        CommandEntry entry = entryFor(command);
        return entry != null ? entry.lifecycle : CommandLifecycle.FINISHED;
    }

    private void queueDefaultCommands() {
        for (Subsystem subsystem : subsystems) {
            Command defaultCommand = subsystem.getDefaultCommand();
            if (defaultCommand == null || entryFor(defaultCommand) != null) continue;
            boolean busy = entries.stream()
                    .anyMatch(entry -> requirementsOf(entry.command).contains(subsystem));
            if (!busy) {
                schedule(defaultCommand);
            }
        }
    }

    private CommandEntry entryFor(Command command) {
        for (CommandEntry e : entries) {
            if (e.command == command) return e;
        }
        return null;
    }

    private Set<Command> conflictsFor(Command command) {
        return entries.stream().filter(
                commandEntry -> commandEntry.command != command && requirementsOf(commandEntry.command).stream().anyMatch(
                        token -> requirementsOf(command).contains(token)
                )
        ).filter(entry -> entry.lifecycle==CommandLifecycle.RUNNING).map(commandEntry -> commandEntry.command).collect(java.util.stream.Collectors.toSet());
    }

    // Command is only a lifecycle; metadata lives on CommandBase. A bare
    // Command implementation gets no requirements and default behavior.
    private static Set<Token> requirementsOf(Command command) {
        return command instanceof CommandBase
                ? ((CommandBase) command).getRequirements()
                : java.util.Collections.emptySet();
    }

    private static Priority priorityOf(Command command) {
        return command instanceof CommandBase
                ? ((CommandBase) command).priority()
                : Priority.defaultPriority();
    }

    private static InterruptionBehavior interruptionBehaviorOf(Command command) {
        return command instanceof CommandBase
                ? ((CommandBase) command).getInterruptionBehavior()
                : InterruptionBehavior.CANCEL_SELF;
    }

    private static ConflictBehavior conflictBehaviorOf(Command command) {
        return command instanceof CommandBase
                ? ((CommandBase) command).getConflictBehavior()
                : ConflictBehavior.OVERRIDE;
    }

    private static BlockedBehavior blockedBehaviorOf(Command command) {
        return command instanceof CommandBase
                ? ((CommandBase) command).getBlockedBehavior()
                : BlockedBehavior.CANCEL;
    }

    private void finish(CommandEntry entry, EndCondition endCondition) {
        entries.remove(entry);
        if (entry.lifecycle==CommandLifecycle.QUEUED) return;
        entry.command.end(endCondition);
    }


    public Command ownerOf(Token token) {
        return entries.stream()
                .filter(entry -> entry.lifecycle == CommandLifecycle.RUNNING)
                .filter(entry -> requirementsOf(entry.command).contains(token))
                .findFirst()
                .map(entry -> entry.command)
                .orElse(null);
    }
}
