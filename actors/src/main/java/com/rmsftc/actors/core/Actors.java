package com.rmsftc.actors.core;

import com.rmsftc.actors.messaging.DeadLetter;

import java.util.List;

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
    public static <M> ActorRef<M> spawn(String name,
                                        java.util.function.Consumer<com.rmsftc.actors.behavior.Behavior<M>> behavior) {
        return spawn(com.rmsftc.actors.behavior.FunctionalActor.of(name, behavior));
    }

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
