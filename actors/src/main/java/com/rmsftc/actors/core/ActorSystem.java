package com.rmsftc.actors.core;

import com.rmsftc.actors.logging.Log;

import com.rmsftc.actors.messaging.DeadLetter;

import java.util.ArrayList;
import java.util.List;

/** Default {@link IActorSystem}: tick-driven, budgeted, single-threaded. */
public final class ActorSystem implements IActorSystem {
    private final List<Actor<?>> actors = new ArrayList<>();
    private final List<DeadLetter> deadLetters = new ArrayList<>();
    private int messageBudget = 16;

    @Override
    public <M> ActorRef<M> spawn(Actor<M> actor) {
        actor.attach(this);
        if (!actors.contains(actor)) {
            actors.add(actor);
        }
        return actor.ref();
    }

    @Override
    public void stop(Actor<?> actor) {
        actors.remove(actor);
        actor.stop();
    }

    @Override
    public void reset() {
        for (Actor<?> actor : new ArrayList<>(actors)) {
            actor.stop();
        }
        actors.clear();
        deadLetters.clear();
    }

    @Override
    public void tick() {
        for (Actor<?> actor : new ArrayList<>(actors)) {
            actor.process(messageBudget);
        }
    }

    @Override
    public void setMessageBudget(int budget) {
        messageBudget = Math.max(1, budget);
    }

    @Override
    public List<Actor<?>> registered() {
        return new ArrayList<>(actors);
    }

    @Override
    public List<DeadLetter> deadLetters() {
        return new ArrayList<>(deadLetters);
    }

    void deadLetter(String recipient, Object message, String reason) {
        deadLetters.add(new DeadLetter(recipient, message, reason));
        Log.log("actors", "dead letter to " + recipient + ": " + reason);
    }

    void reportFailure(String actor, Object message, RuntimeException failure) {
        deadLetters.add(new DeadLetter(actor, message, "handler threw: " + failure));
        Log.log("actors", actor + " handler threw: " + failure);
    }
}
