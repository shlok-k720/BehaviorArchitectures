package com.rmsftc.cmd2.frp;

import com.rmsftc.cmd2.behavior.EndCondition;
import com.rmsftc.cmd2.validation.Validate;

/**
 * A stream that finishes after a fixed number of milliseconds.
 * Suspending pauses the timer; resuming continues where it left off.
 */
public class WaitStream extends Stream<Boolean> {
    private final long durationMs;
    private long startMs;
    private long remainingMs;

    public WaitStream(long durationMs) {
        super("Wait(" + Validate.durationMs(durationMs, "WaitStream durationMs") + "ms)");
        this.durationMs = durationMs;
        this.remainingMs = durationMs;
        completeWhen(v -> v);
    }

    @Override
    public void initialize() {
        super.initialize();
        remainingMs = durationMs;
        startMs = System.currentTimeMillis();
    }

    @Override
    public void resume() {
        super.resume();
        startMs = System.currentTimeMillis() - (durationMs - remainingMs);
    }

    @Override
    public void end(EndCondition condition) {
        if (condition == EndCondition.SUSPENDED) {
            remainingMs = Math.max(0,
                    durationMs - (System.currentTimeMillis() - startMs));
        }
    }

    @Override
    protected Boolean compute() {
        return System.currentTimeMillis() - startMs >= durationMs;
    }
}
