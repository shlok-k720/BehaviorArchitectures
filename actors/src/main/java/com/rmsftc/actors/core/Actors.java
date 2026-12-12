package com.rmsftc.actors.core;

import com.rmsftc.actors.messaging.DeadLetter;

import java.util.ArrayList;
import java.util.List;

/**
 * The actor runtime: a registry ticked once per OpMode loop. Each tick,
 * every actor processes up to {@link #setMessageBudget} messages from its
 * mailbox, so one flooded actor cannot starve the loop.
 *
 * <pre>
 * Actors.spawn(shooter);
 * // in the OpMode loop:
 * Actors.tick();
 * </pre>
 */
public final class Actors {
    private static final List<Actor<?>> actors = new ArrayList<>();
    private static final List<DeadLetter> deadLetters = new ArrayList<>();
    private static int messageBudget = 16;

    private Actors() {
    }

    public static <M> ActorRef<M> spawn(Actor<M> actor) {
        if (!actors.contains(actor)) {
            actors.add(actor);
        }
        return actor.ref();
    }

    public static void stop(Actor<?> actor) {
        actors.remove(actor);
        actor.stop();
    }

    /** Stops every actor and clears the registry. Call at OpMode init. */
    public static void reset() {
        for (Actor<?> actor : new ArrayList<>(actors)) {
            actor.stop();
        }
        actors.clear();
        deadLetters.clear();
    }

    /** Max messages each actor processes per tick. Default 16. */
    public static void setMessageBudget(int budget) {
        messageBudget = Math.max(1, budget);
    }

    /** Processes mailboxes and timers. Call once per loop. */
    public static void tick() {
        for (Actor<?> actor : new ArrayList<>(actors)) {
            actor.process(messageBudget);
        }
    }

    public static List<Actor<?>> registered() {
        return new ArrayList<>(actors);
    }

    /** Messages that could not be delivered, oldest first. */
    public static List<DeadLetter> deadLetters() {
        return new ArrayList<>(deadLetters);
    }

    static void deadLetter(String recipient, Object message, String reason) {
        deadLetters.add(new DeadLetter(recipient, message, reason));
    }

    static void reportFailure(String actor, Object message, RuntimeException failure) {
        deadLetters.add(new DeadLetter(actor, message,
                "handler threw: " + failure));
    }
}
