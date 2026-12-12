package com.rmsftc.cmd2.command;

import com.rmsftc.cmd2.behavior.EndCondition;

/**
 * The simplest possible command contract: a name and a lifecycle.
 * Everything else — requirements, priority, conflict behavior, decorators,
 * scheduling helpers — lives on {@link CommandBase}. Implement this
 * interface directly only if you want a bare command with no requirements
 * and default behavior; extend {@link CommandBase} for everything else.
 */
public interface Command {
    String getName();

    /** Called once when the command starts running. */
    void initialize();

    /** Called every scheduler tick while the command is running. */
    void execute();

    /** True when the command has finished on its own. */
    boolean done();

    /**
     * Called when the command stops: {@link EndCondition#NATURALLY} if it
     * finished, {@link EndCondition#INTERRUPTED} if it was cancelled or
     * overridden, {@link EndCondition#SUSPENDED} if it was paused and will
     * resume later (so {@code end} can be called more than once over a
     * command's life, once per pause plus once at the end).
     */
    void end(EndCondition endCondition);

    static CommandBuilder builder() {
        return new CommandBuilder();
    }

    /** A command that does nothing and finishes immediately. */
    Command NOOP = builder().setName("NOOP").build();
}
