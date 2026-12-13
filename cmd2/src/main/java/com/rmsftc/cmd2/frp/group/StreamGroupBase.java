package com.rmsftc.cmd2.frp.group;

import com.rmsftc.cmd2.behavior.EndCondition;
import com.rmsftc.cmd2.command.Command;
import com.rmsftc.cmd2.frp.Stream;
import com.rmsftc.cmd2.requirements.Token;
import com.rmsftc.cmd2.scheduler.ComposedStreams;
import com.rmsftc.cmd2.validation.Validate;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Base class for command groups: a command made of child commands.
 * The group's requirements are the union of its children's, snapshot at
 * construction, so the group conflicts with other commands as one unit —
 * configure children before composing them; adding requirements to a
 * child afterwards does not change the group. Children are driven
 * directly by the group, not scheduled separately — a child instance
 * belongs to its group and must not be scheduled on its own or added to
 * another group.
 *
 * <p>Subclasses decide which children run when, using the helpers here:
 * {@link #initializeChild}, {@link #executeChild} (returns true when the
 * child finished this tick), and {@link #endChild}. Suspend and resume
 * are handled here: suspending the group ends running children with
 * {@link EndCondition#SUSPENDED} and remembers them; {@link #resume}
 * re-tracks them and calls each child's {@code resume()} (not
 * {@code initialize()} again). {@link #end} ends every child that is
 * still running; children already suspended are not ended a second time.
 */
public abstract class StreamGroupBase extends Stream<Boolean> {
    protected final List<Command> children;
    private final List<Command> runningChildren = new ArrayList<>();
    private final List<Command> suspendedChildren = new ArrayList<>();

    protected StreamGroupBase(String name, Command... children) {
        this(name, Arrays.asList(Validate.noNulls(children, name + " children")));
    }

    /** List form: build the child list however you like, no toArray. */
    protected StreamGroupBase(String name, List<? extends Command> children) {
        super(name);
        // group value is its done state; see compute() in subclasses
        completeWhen(v -> v);
        Validate.noNulls(children, name + " children");
        this.children = new ArrayList<>(children);
        for (Command child : this.children) {
            ComposedStreams.markComposed(child, name);
            addRequirements(child.getRequirements().toArray(new Token[0]));
        }
    }

    public List<Command> getChildren() {
        return Collections.unmodifiableList(children);
    }

    /** Clears child bookkeeping for a fresh run. Subclasses call super first. */
    @Override
    public void initialize() {
        super.initialize();
        runningChildren.clear();
        suspendedChildren.clear();
    }

    /** Re-tracks suspended children and resumes each one. */
    @Override
    public void resume() {
        super.resume();
        if (suspendedChildren.isEmpty()) return;
        List<Command> resumed = new ArrayList<>(suspendedChildren);
        suspendedChildren.clear();
        runningChildren.addAll(resumed);
        for (Command child : resumed) {
            child.resume();
        }
    }

    /** Starts a child: initializes it and tracks it as running. */
    protected void initializeChild(Command child) {
        runningChildren.add(child);
        child.initialize();
    }

    /**
     * Ticks a running child once, trusting its {@code execute()} return
     * value alone. Returns true if the child finished this tick (it has
     * already been ended with {@link EndCondition#NATURALLY} and
     * untracked).
     */
    protected boolean executeChild(Command child) {
        if (child.execute()) {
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

    protected int suspendedChildCount() {
        return suspendedChildren.size();
    }

    /**
     * Ends every still-running child with the group's end condition.
     * A suspended group suspends its children (remembered for
     * {@link #resume}); an interrupted group interrupts them. A final end
     * after a suspend does not end the suspended children a second time.
     * Subclasses that override {@code end} must call
     * {@code super.end(condition)}.
     */
    @Override
    public void end(EndCondition endCondition) {
        if (endCondition == EndCondition.SUSPENDED) {
            suspendedChildren.clear();
            suspendedChildren.addAll(runningChildren);
            for (Command child : new ArrayList<>(runningChildren)) {
                endChild(child, EndCondition.SUSPENDED);
            }
            return;
        }
        suspendedChildren.clear();
        // Children still running when the group ends naturally (race or
        // deadline) did not finish themselves: they were interrupted.
        EndCondition childCondition = endCondition == EndCondition.NATURALLY
                ? EndCondition.INTERRUPTED
                : endCondition;
        for (Command child : new ArrayList<>(runningChildren)) {
            endChild(child, childCondition);
        }
    }

    /** Snapshot of currently running children, for ticking. */
    protected List<Command> snapshotRunningChildren() {
        return new ArrayList<>(runningChildren);
    }
}
