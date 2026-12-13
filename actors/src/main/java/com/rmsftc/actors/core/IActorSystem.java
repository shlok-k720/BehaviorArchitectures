package com.rmsftc.actors.core;

import com.rmsftc.actors.messaging.DeadLetter;

import java.util.List;

/**
 * An actor runtime instance. The static {@link Actors} facade delegates to
 * a shared instance; create your own for isolation (tests, multiple
 * OpModes, separate budgets).
 */
public interface IActorSystem {
    /** Spawns an actor, or respawns a stopped one (stopped flag cleared). */
    <M> ActorRef<M> spawn(Actor<M> actor);

    void stop(Actor<?> actor);

    /** Stops the actor behind a ref, e.g. {@code system.stop(shooterRef)}. */
    default void stop(ActorRef<?> ref) {
        Validate.requireNonNull("ref", ref,
                "pass the ref returned by spawn, e.g. stop(shooterRef)");
        stop(ref.actor());
    }

    /** Stops every actor and clears the registry. */
    void reset();

    /** Processes mailboxes and timers. Call once per loop. */
    void tick();

    /**
     * Max messages each actor processes per tick. Negative budgets
     * throw; 0 is clamped to 1 so mail always makes progress.
     */
    void setMessageBudget(int budget);

    List<Actor<?>> registered();

    List<DeadLetter> deadLetters();
}
