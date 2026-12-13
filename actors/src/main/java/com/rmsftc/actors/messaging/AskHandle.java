package com.rmsftc.actors.messaging;

import com.rmsftc.actors.core.ActorRef;
import com.rmsftc.actors.core.Validate;

/**
 * The pending reply to an {@link ActorRef#ask}. Poll {@link #isDone()}
 * each loop; {@link #get()} returns the reply once it arrives.
 */
public final class AskHandle<R> {
    private R reply;
    private boolean done;
    private long deadlineMs = -1;

    /**
     * Sets a deadline; {@link #isTimedOut()} turns true after it.
     * A timeout of 0 means the deadline is already reached.
     */
    public AskHandle<R> withTimeout(long timeoutMs) {
        Validate.requireNonNegative("timeoutMs", timeoutMs,
                "pass a timeout of 0 or more milliseconds, e.g. withTimeout(500)");
        deadlineMs = System.currentTimeMillis() + timeoutMs;
        return this;
    }

    public boolean isTimedOut() {
        return !done && deadlineMs >= 0 && System.currentTimeMillis() > deadlineMs;
    }

    public void complete(R reply) {
        Validate.requireNonNull("reply", reply,
                "reply with a real value; null would be indistinguishable from no reply yet");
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
