package com.rmsftc.actors.messaging;

/** Handle for a scheduled timer message; {@link #cancel()} stops it. */
public final class TimerHandle {
    boolean cancelled;

    public void cancel() {
        cancelled = true;
    }

    public boolean isCancelled() {
        return cancelled;
    }
}
