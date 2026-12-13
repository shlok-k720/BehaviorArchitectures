package com.rmsftc.actors.behavior;

import com.rmsftc.actors.core.Actor;
import com.rmsftc.actors.core.Validate;

import java.util.function.Consumer;

/** An Actor defined by a {@link Behavior} instead of a subclass. */
public final class FunctionalActor<M> extends Actor<M> {
    private final Behavior<M> behavior;

    private FunctionalActor(String name, Behavior<M> behavior) {
        super(name);
        this.behavior = behavior;
    }

    public static <M> FunctionalActor<M> of(String name, Consumer<Behavior<M>> build) {
        Validate.requireName("name", name);
        Validate.requireNonNull("build", build,
                "pass a behavior table builder, e.g. FunctionalActor.of(\"intake\", b -> b.on(...))");
        Behavior<M> behavior = Behavior.create();
        build.accept(behavior);
        return new FunctionalActor<>(name, behavior);
    }

    /** An actor running an already-built handler table. */
    public static <M> FunctionalActor<M> of(String name, Behavior<M> behavior) {
        Validate.requireName("name", name);
        Validate.requireNonNull("behavior", behavior,
                "pass a handler table, e.g. FunctionalActor.of(\"intake\", Behavior.create().on(...))");
        return new FunctionalActor<>(name, behavior);
    }

    @Override
    protected void receive(M message) {
        behavior.asConsumer(this).accept(message);
    }
}
