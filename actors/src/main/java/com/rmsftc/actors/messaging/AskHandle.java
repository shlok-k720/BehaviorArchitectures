package com.rmsftc.actors.messaging;

/**
 * The pending reply to an {@link ActorRef#ask}. Poll {@link #isDone()}
 * each loop; {@link #get()} returns the reply once it arrives.
 */
public final class AskHandle<R> {
    private R reply;
    private boolean done;
    private long deadlineMs = -1;

    /** Sets a deadline; {@link #isTimedOut()} turns true after it. */
    public AskHandle<R> withTimeout(long timeoutMs) {
        deadlineMs = System.currentTimeMillis() + timeoutMs;
        return this;
    }

    public boolean isTimedOut() {
        return !done && deadlineMs >= 0 && System.currentTimeMillis() > deadlineMs;
    }

    public void complete(R reply) {
        this.reply = reply;
        this.done = true;
    }

    public boolean isDone() {
        return done;
    }

    /** The reply, or null if it has not arrived yet. */
    public R get() {
        return reply;
    }
}
