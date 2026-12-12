package com.rmsftc.actors;

/**
 * A typed handle to an actor. {@link #tell} only accepts the actor's own
 * message type, so sending the wrong message is a compile error.
 */
public final class ActorRef<M> {
    private final Actor<M> actor;

    ActorRef(Actor<M> actor) {
        this.actor = actor;
    }

    /** Queues a message for the actor. It runs on a later tick. */
    public void tell(M message) {
        actor.enqueue(message);
    }

    public String getName() {
        return actor.getName();
    }
}
