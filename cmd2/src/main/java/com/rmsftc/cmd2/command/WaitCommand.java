package com.rmsftc.cmd2.command;

import com.rmsftc.cmd2.frp.Stream;

/** A stream that finishes after a fixed number of milliseconds. */
public class WaitCommand extends Stream<Boolean> {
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
    protected Boolean compute() {
        return System.currentTimeMillis() - startMs >= durationMs;
    }

    @Override
    public boolean done() {
        return get();
    }
}
