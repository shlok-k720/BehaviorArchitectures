package com.rmsftc.cmd2.group;

import com.rmsftc.cmd2.behavior.EndCondition;
import com.rmsftc.cmd2.command.Command;
import com.rmsftc.cmd2.command.CommandBase;
import com.rmsftc.cmd2.requirements.Token;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Base class for command groups: a command made of child commands.
 * The group's requirements are the union of its children's, so the group
 * conflicts with other commands as one unit. Children are driven directly
 * by the group, not scheduled separately — a child instance belongs to its
 * group and must not be scheduled on its own or added to another group.
 *
 * <p>Subclasses decide which children run when, using the helpers here:
 * {@link #initializeChild}, {@link #executeChild} (returns true when the
 * child finished this tick), and {@link #endChild}. {@link #end} ends
 * every child that is still running.
 */
public abstract class CommandGroupBase extends com.rmsftc.cmd2.frp.Stream<Boolean> {
    protected final List<Command> children;
    private final List<Command> runningChildren = new ArrayList<>();

    protected CommandGroupBase(String name, Command... children) {
        super(name);
        // group value is its done state; see compute() in subclasses
        this.children = new ArrayList<>(Arrays.asList(children));
        for (Command child : this.children) {
            com.rmsftc.cmd2.scheduler.ComposedCommands.markComposed(child, name);
            if (child instanceof CommandBase) {
                addRequirements(((CommandBase) child).getRequirements().toArray(new Token[0]));
            }
        }
    }

    public List<Command> getChildren() {
        return Collections.unmodifiableList(children);
    }

    /** Starts a child: initializes it and tracks it as running. */
    protected void initializeChild(Command child) {
        runningChildren.add(child);
        child.initialize();
    }

    /**
     * Ticks a running child once. Returns true if the child finished this
     * tick (it has already been ended with {@link EndCondition#NATURALLY}
     * and untracked).
     */
    protected boolean executeChild(Command child) {
        if (child.execute() || child.done()) {
            runningChildren.remove(child);
            child.end(EndCondition.NATURALLY);
            return true;
        }
        return false;
    }

    /** Ends a running child early and untracks it. No-op if not running. */
    protected void endChild(Command child, EndCondition condition) {
        if (runningChildren.remove(child)) {
            child.end(condition);
        }
    }

    protected boolean isChildRunning(Command child) {
        return runningChildren.contains(child);
    }

    protected int runningChildCount() {
        return runningChildren.size();
    }

    /**
     * Ends every still-running child with the group's end condition.
     * A suspended group suspends its children; an interrupted group
     * interrupts them. Subclasses that override {@code end} must call
     * {@code super.end(condition)}.
     */
    @Override
    public void end(EndCondition endCondition) {
        // Children still running when the group ends naturally (race or
        // deadline) did not finish themselves: they were interrupted.
        EndCondition childCondition = endCondition == EndCondition.NATURALLY
                ? EndCondition.INTERRUPTED
                : endCondition;
        for (Command child : new ArrayList<>(runningChildren)) {
            endChild(child, childCondition);
        }
    }

    /**
     * Re-initializes the children that were running when the group was
     * suspended. Groups call this from {@code loop} on the first tick
     * after resuming; see {@link SequentialCommandGroup} for the pattern.
     * Children ended with {@link EndCondition#SUSPENDED} keep their state,
     * so this only re-tracks them — it does not call {@code initialize}
     * again.
     */
    protected void resumeChildren(List<Command> suspendedChildren) {
        runningChildren.addAll(suspendedChildren);
    }

    /** Snapshot of currently running children, for suspend bookkeeping. */
    protected List<Command> snapshotRunningChildren() {
        return new ArrayList<>(runningChildren);
    }
}
