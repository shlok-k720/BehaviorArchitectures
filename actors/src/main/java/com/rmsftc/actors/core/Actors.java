package com.rmsftc.actors.core;

import com.rmsftc.actors.behavior.Behavior;
import com.rmsftc.actors.behavior.FunctionalActor;
import com.rmsftc.actors.messaging.DeadLetter;

import java.util.List;
import java.util.function.Consumer;

/**
 * Static facade over the shared {@link ActorSystem} instance
 * ({@link ActorSystem#getInstance()}), for the common case of one
 * runtime per OpMode. For isolation, use {@link ActorSystemImpl} directly.
 *
 * <pre>
 * Actors.spawn(shooter);
 * // in the OpMode loop:
 * Actors.tick();
 * </pre>
 */
public final class Actors {
    private static ActorSystem SYSTEM = new ActorSystemImpl();

    private Actors() {
    }

    /** The shared system behind this facade; same as {@link ActorSystem#getInstance()}. */
    public static ActorSystem system() {
        return SYSTEM;
    }

    /** Replaces the shared system (install before spawning anything). */
    public static void setInstance(ActorSystem system) {
        if (system == null) throw new NullPointerException("system");
        SYSTEM = system;
    }

    /**
     * Spawns an actor from a behavior table — no subclass needed:
     * {@code Actors.spawn("intake", b -> b.on(Run.class, (ctx, msg) -> ...))}.
     */
    public static <M> ActorRef<M> spawn(String name, Consumer<Behavior<M>> behavior) {
        Validate.requireName("name", name);
        Validate.requireNonNull("behavior", behavior,
                "pass a behavior table builder, e.g. Actors.spawn(\"intake\", b -> b.on(...))");
        return spawn(FunctionalActor.of(name, behavior));
    }

    /** Spawns an actor running an already-built handler table. */
    public static <M> ActorRef<M> spawn(String name, Behavior<M> behavior) {
        Validate.requireName("name", name);
        Validate.requireNonNull("behavior", behavior,
                "pass a handler table, e.g. Actors.spawn(\"intake\", Behavior.create().on(...))");
        return spawn(FunctionalActor.of(name, behavior));
    }

    /**
     * Spawns an actor, or respawns one that was stopped: its stopped
     * flag is cleared and {@code onStart} runs again on the next tick.
     */
    public static <M> ActorRef<M> spawn(Actor<M> actor) {
        Validate.requireNonNull("actor", actor,
                "pass the actor to spawn, e.g. Actors.spawn(new ShooterActor())");
        return SYSTEM.spawn(actor);
    }

    public static void stop(Actor<?> actor) {
        Validate.requireNonNull("actor", actor,
                "pass the actor to stop, or stop by ref: Actors.stop(shooterRef)");
        SYSTEM.stop(actor);
    }

    /**
     * Stops the actor behind a ref — the common case, since refs are
     * what spawn hands back: {@code Actors.stop(shooter)}.
     */
    public static void stop(ActorRef<?> ref) {
        Validate.requireNonNull("ref", ref,
                "pass the ref returned by spawn, e.g. Actors.stop(shooterRef)");
        SYSTEM.stop(ref);
    }

    /** Stops every actor and clears the registry. Call at OpMode init. */
    public static void reset() {
        SYSTEM.reset();
    }

    /** Max messages each actor processes per tick. Default 16. */
    public static void setMessageBudget(int budget) {
        Validate.requireNonNegative("budget", budget,
                "pass 0 or more messages per actor per tick (0 is clamped to 1), e.g. setMessageBudget(16)");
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
