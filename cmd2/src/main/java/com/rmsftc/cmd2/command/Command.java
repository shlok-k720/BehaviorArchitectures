package com.rmsftc.cmd2.command;

import com.rmsftc.cmd2.behavior.EndCondition;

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
 * ({@link com.rmsftc.cmd2.frp.Stream} extends {@link CommandBase}):
 * FRP is the main authoring style, and plain commands are the fallback
 * for lifecycle-shaped logic.
 */
@FunctionalInterface
public interface Command {
    /**
     * Called every scheduler tick while the command is running.
     * Return {@code true} when the command is finished, {@code false} to
     * keep running. (A command may also finish by returning true from
     * {@link #done}; either one ends it.)
     */
    boolean execute();

    default String getName() {
        return "Command";
    }

    /** Called once when the command starts running. */
    default void initialize() {
    }

    /** True when the command has finished on its own. */
    default boolean done() {
        return false;
    }

    /**
     * Called when the command stops: {@link EndCondition#NATURALLY} if it
     * finished, {@link EndCondition#INTERRUPTED} if it was cancelled or
     * overridden, {@link EndCondition#SUSPENDED} if it was paused and will
     * resume later (so {@code end} can be called more than once over a
     * command's life, once per pause plus once at the end).
     */
    default void end(EndCondition endCondition) {
    }

    /** Subsystems/tokens this command claims. Empty for a bare lambda. */
    default java.util.Set<com.rmsftc.cmd2.requirements.Token> getRequirements() {
        return java.util.Collections.emptySet();
    }

    default com.rmsftc.cmd2.priority.Priority priority() {
        return com.rmsftc.cmd2.priority.Priority.defaultPriority();
    }

    default com.rmsftc.cmd2.behavior.InterruptionBehavior getInterruptionBehavior() {
        return com.rmsftc.cmd2.behavior.InterruptionBehavior.CANCEL_SELF;
    }

    default com.rmsftc.cmd2.behavior.ConflictBehavior getConflictBehavior() {
        return com.rmsftc.cmd2.behavior.ConflictBehavior.OVERRIDE;
    }

    default com.rmsftc.cmd2.behavior.BlockedBehavior getBlockedBehavior() {
        return com.rmsftc.cmd2.behavior.BlockedBehavior.CANCEL;
    }

    static CommandBuilder builder() {
        return new CommandBuilder();
    }

    /** A command that does nothing and finishes immediately. */
    Command NOOP = () -> true;
}
