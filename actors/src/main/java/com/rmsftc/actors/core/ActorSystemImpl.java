package com.rmsftc.actors.core;

import com.rmsftc.utils.logger.Logger;
import com.rmsftc.actors.logging.LogType;
import com.rmsftc.actors.logging.Fault;
import com.rmsftc.actors.logging.Faults;
import com.rmsftc.actors.messaging.DeadLetter;
import com.rmsftc.actors.inspect.ActorSystemSnapshot;

import java.util.ArrayList;
import java.util.List;

/** Default {@link ActorSystem}: tick-driven, budgeted, single-threaded. */
public final class ActorSystemImpl implements ActorSystem {
    private final List<Actor<?>> actors = new ArrayList<>();
    private final List<DeadLetter> deadLetters = new ArrayList<>();
    private int messageBudget = 16;

    /**
     * Spawns an actor, or respawns one that was stopped (in this or
     * another system): the stopped flag is cleared, children queued
     * before the parent was spawned are spawned here, and
     * {@code onStart} runs again on the next tick.
     */
    @Override
    public <M> ActorRef<M> spawn(Actor<M> actor) {
        Validate.requireNonNull("actor", actor,
                "pass the actor to spawn, e.g. system.spawn(new ShooterActor())");
        boolean respawn = actor.isStopped();
        boolean known = actors.contains(actor);
        actor.attach(this);
        if (!known) {
            actors.add(actor);
        }
        if (respawn) {
            Logger.info(LogType.ACTORS, "actors", actor.getName() + " respawned");
        } else if (!known) {
            Logger.info(LogType.ACTORS, "actors", actor.getName() + " spawned");
        }
        return actor.ref();
    }

    @Override
    public void stop(Actor<?> actor) {
        Validate.requireNonNull("actor", actor,
                "pass the actor to stop, or stop by ref: stop(shooterRef)");
        actors.remove(actor);
        actor.stop();
    }

    @Override
    public void reset() {
        Logger.info(LogType.ACTORS, "actors", "reset: stopping " + actors.size()
                + " actor(s), clearing " + deadLetters.size()
                + " dead letter(s)");
        for (Actor<?> actor : new ArrayList<>(actors)) {
            actor.stop();
        }
        actors.clear();
        deadLetters.clear();
        Faults.clear(Fault.DEAD_LETTER);
    }

    /**
     * One tick: every registered actor gets its {@code onTick} hook,
     * fires due timers, then processes up to the message budget.
     * Actors spawned during the tick first run on the next tick.
     */
    @Override
    public void tick() {
        for (Actor<?> actor : new ArrayList<>(actors)) {
            actor.process(messageBudget);
        }
    }

    @Override
    public void setMessageBudget(int budget) {
        Validate.requireNonNegative("budget", budget,
                "pass 0 or more messages per actor per tick (0 is clamped to 1), e.g. setMessageBudget(16)");
        messageBudget = Math.max(1, budget);
    }

    @Override
    public List<Actor<?>> registered() {
        return new ArrayList<>(actors);
    }

    @Override
    public ActorSystemSnapshot snapshot() {
        return ActorSystemSnapshot.of(
                registered(), deadLetters(), messageBudget);
    }

    @Override
    public List<DeadLetter> deadLetters() {
        return new ArrayList<>(deadLetters);
    }

    void deadLetter(String recipient, Object message, String reason) {
        deadLetters.add(new DeadLetter(recipient, message, reason));
        Logger.warn(LogType.ACTORS, "actors", "dead letter to " + recipient + ": " + reason);
        Faults.raise(Fault.DEAD_LETTER,
                "dead letter to " + recipient + ": " + reason);
    }

    void reportFailure(String actor, Object message, RuntimeException failure) {
        deadLetters.add(new DeadLetter(actor, message, "handler threw: " + failure));
        Logger.error(LogType.ACTORS, "actors", actor + " handler threw: " + failure);
        Faults.raise(Fault.DEAD_LETTER,
                actor + " handler threw: " + failure);
    }
}
