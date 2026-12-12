package com.rmsftc.cmd2.command;

import com.rmsftc.cmd2.behavior.EndCondition;

/** Waits a fixed number of milliseconds, then finishes. */
public class WaitCommand extends CommandBase {
    private final long durationMs;
    private long startMs;

    public WaitCommand(long durationMs) {
        super("Wait(" + durationMs + "ms)");
        this.durationMs = durationMs;
    }

    @Override
    public void initialize() {
        startMs = System.currentTimeMillis();
    }

    @Override
    public void execute() {
    }

    @Override
    public boolean done() {
        return System.currentTimeMillis() - startMs >= durationMs;
    }

    @Override
    public void end(EndCondition endCondition) {
    }
}
