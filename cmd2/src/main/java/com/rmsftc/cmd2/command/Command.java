package com.rmsftc.cmd2.command;

import com.rmsftc.cmd2.behavior.BlockedBehavior;
import com.rmsftc.cmd2.behavior.CommandLifecycle;
import com.rmsftc.cmd2.behavior.ConflictBehavior;
import com.rmsftc.cmd2.behavior.EndCondition;
import com.rmsftc.cmd2.behavior.InterruptionBehavior;
import com.rmsftc.cmd2.behavior.ScheduleResult;
import com.rmsftc.cmd2.frp.Stream;
import com.rmsftc.cmd2.priority.Priority;
import com.rmsftc.cmd2.requirements.Token;
import com.rmsftc.cmd2.scheduler.Scheduler;

import java.util.Collections;
import java.util.Set;

/**
 * A command: one thing the robot does over time. This is a functional
 * interface — {@link #execute} is the only method you must write, so a
 * command can be a lambda:
 *
 * <pre>
 * Command spinUp = () -&gt; shooter.atSpeed();
 * </pre>
 *
 * Everything else has a default. In cmd2, most commands are streams
 * ({@link Stream} extends {@link CommandBase}):
 * FRP is the main authoring style, and plain commands are the fallback
 * for lifecycle-shaped logic.
 */
@FunctionalInterface
public interface Command {
    /**
     * Called every scheduler tick while the command is running.
     * Return {@code true} when the command is finished, {@code false} to
     * keep running. The scheduler (and groups/decorators driving a child)
     * trust this return value alone — they do not also poll {@link #done}
     * after it, so a raw {@code Command} must report completion here.
     * {@link CommandBase} wires {@code execute()} to {@code loop()} +
     * {@code done()} for you.
     */
    boolean execute();

    default String getName() {
        return "Command";
    }

    /** Called once when the command starts running. */
    default void initialize() {
    }

    /**
     * Called when a suspended command starts running again, instead of
     * {@link #initialize} (which is not called again). State kept across
     * the pause is still there; override to re-acquire hardware, restart
     * timers, or reschedule inner commands. The default does nothing.
     */
    default void resume() {
    }

    /**
     * True when the command has finished on its own. This is a query for
     * {@link CommandBase} subclasses and manual polling; the scheduler
     * itself finishes a command based on {@link #execute}'s return value
     * only, so {@code done()} is never polled a second time per tick.
     */
    default boolean done() {
        return false;
    }

    /**
     * Called when the command stops: {@link EndCondition#NATURALLY} if it
     * finished, {@link EndCondition#INTERRUPTED} if it was cancelled or
     * overridden, {@link EndCondition#SUSPENDED} if it was paused and will
     * resume later (see {@link #resume}). So {@code end} can be called
     * once per pause plus once at the final end — but cancelling a
     * command while it is suspended does not call {@code end} a second
     * time: the {@code SUSPENDED} call was the last one.
     */
    default void end(EndCondition endCondition) {
    }

    /** Subsystems/tokens this command claims. Empty for a bare lambda. */
    default Set<Token> getRequirements() {
        return Collections.emptySet();
    }

    default Priority priority() {
        return Priority.defaultPriority();
    }

    default InterruptionBehavior getInterruptionBehavior() {
        return InterruptionBehavior.CANCEL_SELF;
    }

    default ConflictBehavior getConflictBehavior() {
        return ConflictBehavior.OVERRIDE;
    }

    default BlockedBehavior getBlockedBehavior() {
        return BlockedBehavior.CANCEL;
    }

    /** Schedules this command on the shared scheduler. */
    default ScheduleResult schedule() {
        return Scheduler.getInstance().schedule(this);
    }

    /** Cancels this command if it is scheduled. */
    default void cancel() {
        Scheduler.getInstance().cancel(this);
    }

    /** True while this command is queued, running, or suspended. */
    default boolean isScheduled() {
        CommandLifecycle lifecycle = Scheduler.getInstance().getLifecycle(this);
        return lifecycle == CommandLifecycle.QUEUED
                || lifecycle == CommandLifecycle.RUNNING
                || lifecycle == CommandLifecycle.SUSPENDED;
    }

    static CommandBuilder builder() {
        return new CommandBuilder();
    }

    /** A command that does nothing and finishes immediately. */
    Command NOOP = () -> true;
}
