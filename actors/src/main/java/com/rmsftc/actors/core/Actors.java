package com.rmsftc.actors.core;

import com.rmsftc.actors.behavior.Behavior;
import com.rmsftc.actors.behavior.FunctionalActor;
import com.rmsftc.actors.messaging.DeadLetter;

import java.util.List;
import java.util.function.Consumer;

/**
 * Static facade over a shared {@link ActorSystem}, for the common case of
 * one runtime per OpMode. For isolation, use {@link ActorSystem} directly.
 *
 * <pre>
 * Actors.spawn(shooter);
 * // in the OpMode loop:
 * Actors.tick();
 * </pre>
 */
public final class Actors {
    private static final ActorSystem SYSTEM = new ActorSystem();

    private Actors() {
    }

    /** The shared system behind this facade. */
    public static IActorSystem system() {
        return SYSTEM;
    }

    /**
     * Spawns an actor from a behavior table — no subclass needed:
     * {@code Actors.spawn("intake", b -> b.on(Run.class, (ctx, msg) -> ...))}.
     */
    public static <M> ActorRef<M> spawn(String name, Consumer<Behavior<M>> behavior) {
        return spawn(FunctionalActor.of(name, behavior));
    }

    /**
     * Spawns an actor, or respawns one that was stopped: its stopped
     * flag is cleared and {@code onStart} runs again on the next tick.
     */
    public static <M> ActorRef<M> spawn(Actor<M> actor) {
        return SYSTEM.spawn(actor);
    }

    public static void stop(Actor<?> actor) {
        SYSTEM.stop(actor);
    }

    /** Stops every actor and clears the registry. Call at OpMode init. */
    public static void reset() {
        SYSTEM.reset();
    }

    /** Max messages each actor processes per tick. Default 16. */
    public static void setMessageBudget(int budget) {
        SYSTEM.setMessageBudget(budget);
    }

    /** Processes mailboxes and timers. Call once per loop. */
    public static void tick() {
        SYSTEM.tick();
    }

    public static List<Actor<?>> registered() {
        return SYSTEM.registered();
    }

    /** Messages that could not be delivered, oldest first. */
    public static List<DeadLetter> deadLetters() {
        return SYSTEM.deadLetters();
    }
}
