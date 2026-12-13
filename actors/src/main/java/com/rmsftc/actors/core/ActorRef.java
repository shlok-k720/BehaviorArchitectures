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
        Validate.requireNonNull("message", message,
                "pass the message to send to '" + actor.getName()
                        + "', e.g. tell(new Stop()); null messages are not delivered");
        actor.enqueue(message);
    }

    /** The actor behind this ref. Package-private: refs are the public handle. */
    Actor<M> actor() {
        return actor;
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
        Validate.requireNonNull("messageFactory", messageFactory,
                "pass a factory that embeds the reply ref, e.g. ask(replyTo -> new GetSpeed(replyTo))");
        AskHandle<R> handle = new AskHandle<>();
        Actor<R> replyActor = new Actor<R>(actor.getName() + "-reply") {
            @Override
            protected void receive(R reply) {
                handle.complete(reply);
                actor.system().stop(this);
            }
        };
        actor.system().spawn(replyActor);
        M message = messageFactory.apply(replyActor.ref());
        Validate.requireNonNull("messageFactory result", message,
                "the factory must return the message to send, e.g. replyTo -> new GetSpeed(replyTo)");
        tell(message);
        return handle;
    }

    /**
     * {@link #ask(Function)} with a deadline in one call:
     *
     * <pre>
     * AskHandle&lt;Double&gt; speed = shooter.ask(500, replyTo -&gt; new GetSpeed(replyTo));
     * if (speed.isTimedOut()) { ... }  // no reply within 500 ms
     * </pre>
     *
     * A timeout of 0 means the deadline is already reached, so the
     * handle reports timed out unless the reply is already in.
     */
    public <R> AskHandle<R> ask(long timeoutMs, Function<ActorRef<R>, M> messageFactory) {
        Validate.requireNonNegative("timeoutMs", timeoutMs,
                "pass a timeout of 0 or more milliseconds, e.g. ask(500, replyTo -> ...)");
        return ask(messageFactory).withTimeout(timeoutMs);
    }

    public String getName() {
        return actor.getName();
    }
}
