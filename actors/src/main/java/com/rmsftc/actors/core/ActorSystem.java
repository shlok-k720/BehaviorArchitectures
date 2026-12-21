package com.rmsftc.actors.core;

import com.rmsftc.actors.messaging.DeadLetter;
import com.rmsftc.actors.inspect.ActorSystemSnapshot;

import java.util.List;

/**
 * An actor runtime instance. Prefer the shared instance from
 * {@link #getInstance()} (the static {@link Actors} facade delegates to
 * it); create your own {@link ActorSystemImpl} only for isolation
 * (tests, multiple OpModes, separate budgets).
 */
public interface ActorSystem {
    /**
     * The shared system behind the {@link Actors} facade — the same
     * instance as {@link Actors#system()}. Prefer this over
     * {@code new ActorSystemImpl()} unless you need an isolated system.
     */
    static ActorSystem getInstance() {
        return Actors.system();
    }

    /** Replaces the shared system behind {@link Actors} (install before spawning). */
    static void setInstance(ActorSystem system) {
        Actors.setInstance(system);
    }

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

    /**
     * A read-only snapshot of this system right now: every registered
     * actor (mailbox depth, counts, supervision, children) and the dead
     * letters. Never ticks or messages anything, so it is safe to call
     * from a dashboard thread.
     */
    default ActorSystemSnapshot snapshot() {
        return ActorSystemSnapshot.of(registered(), deadLetters(), -1);
    }
}
