package com.rmsftc.actors;

/**
 * The pending reply to an {@link ActorRef#ask}. Poll {@link #isDone()}
 * each loop; {@link #get()} returns the reply once it arrives.
 */
public final class AskHandle<R> {
    private R reply;
    private boolean done;

    void complete(R reply) {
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
