package com.rmsftc.actors.core;

import com.rmsftc.actors.messaging.AskHandle;

import java.util.function.Function;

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

    /**
     * Sends a message that carries a reply address, and returns a handle
     * for the reply. The message factory receives the reply ref to embed:
     *
     * <pre>
     * AskHandle&lt;Double&gt; speed = shooter.ask(replyTo -&gt; new GetSpeed(replyTo));
     * // later, each loop:
     * if (speed.isDone()) telemetry.addData("speed", speed.get());
     * </pre>
     *
     * The actor replies with {@code replyTo.tell(value)}.
     *
     * <p>The actor must already be spawned (the reply actor is spawned
     * into its system); asking an unspawned actor throws
     * {@link IllegalStateException} instead of silently binding it to
     * the global system. Asking a stopped actor queues nothing: the
     * message goes to dead letters and the handle never completes —
     * pair it with {@link AskHandle#withTimeout(long)}.
     */
    public <R> AskHandle<R> ask(Function<ActorRef<R>, M> messageFactory) {
        AskHandle<R> handle = new AskHandle<>();
        Actor<R> replyActor = new Actor<R>(actor.getName() + "-reply") {
            @Override
            protected void receive(R reply) {
                handle.complete(reply);
                actor.system().stop(this);
            }
        };
        actor.system().spawn(replyActor);
        tell(messageFactory.apply(replyActor.ref()));
        return handle;
    }

    public String getName() {
        return actor.getName();
    }
}
