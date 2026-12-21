package com.rmsftc.cmd2.inspect;

import com.rmsftc.cmd2.behavior.BlockedBehavior;
import com.rmsftc.cmd2.behavior.CommandLifecycle;
import com.rmsftc.cmd2.behavior.ConflictBehavior;
import com.rmsftc.cmd2.behavior.InterruptionBehavior;
import com.rmsftc.cmd2.command.Command;
import com.rmsftc.cmd2.frp.Stream;
import com.rmsftc.cmd2.requirements.Token;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * One cmd2 command (usually a stream), as the scheduler saw it when a
 * {@link SchedulerSnapshot} was taken. Plain copy: reading it never ticks
 * or changes anything.
 *
 * <p>If the command is a {@link Stream}, {@link #getValue()} holds its
 * current value as text (streams memoize within a tick, so this is the
 * value the current tick computed). Reading a stream value runs the same code the
 * scheduler's tick runs (a stream's {@code get()} computes from its
 * sources), so a snapshot is exactly as expensive as one extra read of
 * each running stream — and a stream whose {@code get()} throws shows
 * {@code <error: ...>} instead of failing the whole snapshot.
 */
public final class CommandSnapshot {
    private final String name;
    private final String type;
    private final CommandLifecycle lifecycle;
    private final int priority;
    private final List<String> requirements;
    private final InterruptionBehavior interruptionBehavior;
    private final ConflictBehavior conflictBehavior;
    private final BlockedBehavior blockedBehavior;
    private final boolean stream;
    private final String value;

    public CommandSnapshot(String name, String type, CommandLifecycle lifecycle,
                           int priority, List<String> requirements,
                           InterruptionBehavior interruptionBehavior,
                           ConflictBehavior conflictBehavior,
                           BlockedBehavior blockedBehavior,
                           boolean stream, String value) {
        this.name = name;
        this.type = type;
        this.lifecycle = lifecycle;
        this.priority = priority;
        this.requirements = Collections.unmodifiableList(new ArrayList<>(requirements));
        this.interruptionBehavior = interruptionBehavior;
        this.conflictBehavior = conflictBehavior;
        this.blockedBehavior = blockedBehavior;
        this.stream = stream;
        this.value = value;
    }

    /** Snapshot of one command in the given lifecycle state. */
    public static CommandSnapshot of(Command command, CommandLifecycle lifecycle) {
        List<String> requirements = new ArrayList<>();
        for (Token token : command.getRequirements()) {
            requirements.add(token.getName());
        }
        Collections.sort(requirements);
        boolean stream = command instanceof Stream;
        String value = null;
        if (stream) {
            try {
                Object current = ((Stream<?>) command).get();
                value = current == null ? "null" : String.valueOf(current);
            } catch (Throwable t) {
                value = "<error: " + t.getClass().getSimpleName() + ">";
            }
        }
        String name;
        try {
            name = command.getName();
        } catch (Throwable t) {
            name = "<error: " + t.getClass().getSimpleName() + ">";
        }
        return new CommandSnapshot(name, command.getClass().getSimpleName(), lifecycle,
                command.priority().getValue(), requirements,
                command.getInterruptionBehavior(), command.getConflictBehavior(),
                command.getBlockedBehavior(), stream, value);
    }

    /** The command's name. */
    public String getName() {
        return name;
    }

    /** Simple class name, e.g. {@code SequentialStreamGroup}. */
    public String getType() {
        return type;
    }

    /** Queued, running, or suspended. */
    public CommandLifecycle getLifecycle() {
        return lifecycle;
    }

    /** Scheduling priority; higher wins conflicts. */
    public int getPriority() {
        return priority;
    }

    /** Requirement token names, sorted. */
    public List<String> getRequirements() {
        return requirements;
    }

    public InterruptionBehavior getInterruptionBehavior() {
        return interruptionBehavior;
    }

    public ConflictBehavior getConflictBehavior() {
        return conflictBehavior;
    }

    public BlockedBehavior getBlockedBehavior() {
        return blockedBehavior;
    }

    /** True when the command is a {@link Stream} (so it has a value). */
    public boolean isStream() {
        return stream;
    }

    /**
     * Current stream value as text, or {@code null} when the command is
     * not a stream. A stream whose value is {@code null} reads
     * {@code "null"} here, so the two cases stay distinct.
     */
    public String getValue() {
        return value;
    }

    @Override
    public String toString() {
        return name + " [" + lifecycle + "]"
                + (value != null ? " = " + value : "")
                + (requirements.isEmpty() ? "" : " holds " + requirements);
    }
}
