package com.rmsftc.actors.behavior;

import com.rmsftc.actors.core.Actor;

import java.util.function.Consumer;

/** An Actor defined by a {@link Behavior} instead of a subclass. */
public final class FunctionalActor<M> extends Actor<M> {
    private final Behavior<M> behavior;

    private FunctionalActor(String name, Behavior<M> behavior) {
        super(name);
        this.behavior = behavior;
    }

    public static <M> FunctionalActor<M> of(String name, Consumer<Behavior<M>> build) {
        Behavior<M> behavior = Behavior.create();
        build.accept(behavior);
        return new FunctionalActor<>(name, behavior);
    }

    @Override
    protected void receive(M message) {
        behavior.asConsumer(this).accept(message);
    }
}
