package com.rmsftc.actors.behavior;

import com.rmsftc.actors.core.Actor;
import com.rmsftc.actors.core.ActorRef;
import com.rmsftc.actors.messaging.TimerHandle;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * An actor's behavior as a table of message handlers — no subclass, no
 * instanceof chain:
 *
 * <pre>
 * ActorRef&lt;ShooterMessage&gt; shooter = Actors.spawn("shooter", behavior -&gt; behavior
 *     .on(SpinUp.class, (ctx, msg) -&gt; {
 *         motor.setVelocity(msg.velocity);
 *         ctx.become(spinningBehavior);
 *     })
 *     .on(Stop.class, (ctx, msg) -&gt; motor.setPower(0)));
 * </pre>
 *
 * The {@link Context} gives handlers the actor powers: become/becomeStacked
 * (state machines), stash/unstashAll (defer messages), timers (self
 * messages later), spawnChild (supervised children), and self() to pass
 * your own ref to others.
 */
public final class Behavior<M> {
    private final Map<Class<?>, BiConsumer<Context<M>, ?>> handlers = new LinkedHashMap<>();
    private BiConsumer<Context<M>, M> fallback;

    private Behavior() {
    }

    public static <M> Behavior<M> create() {
        return new Behavior<>();
    }

    /** Handles messages of exactly {@code type} (subclasses included). */
    public <T extends M> Behavior<M> on(Class<T> type, BiConsumer<Context<M>, T> handler) {
        handlers.put(type, handler);
        return this;
    }

    /** Handles messages with no specific handler. Default: dead letter. */
    public Behavior<M> otherwise(BiConsumer<Context<M>, M> handler) {
        this.fallback = handler;
        return this;
    }

    @SuppressWarnings("unchecked")
    void dispatch(Context<M> context, M message) {
        for (Map.Entry<Class<?>, BiConsumer<Context<M>, ?>> entry : handlers.entrySet()) {
            if (entry.getKey().isInstance(message)) {
                ((BiConsumer<Context<M>, M>) entry.getValue()).accept(context, message);
                return;
            }
        }
        if (fallback != null) {
            fallback.accept(context, message);
        } else {
            throw new IllegalArgumentException(
                    "No handler for " + message.getClass().getSimpleName());
        }
    }

    /** The actor powers available inside a handler. */
    public static final class Context<M> {
        private final Actor<M> actor;

        Context(Actor<M> actor) {
            this.actor = actor;
        }

        /** Your own ref, to give to others or schedule self-messages. */
        public ActorRef<M> self() {
            return actor.ref();
        }

        /** Switch state: replace the current behavior. */
        public void become(Behavior<M> behavior) {
            actor.become(behavior.asConsumer(actor));
        }

        /** Switch state, remembering the previous behavior for unbecome(). */
        public void becomeStacked(Behavior<M> behavior) {
            actor.becomeStacked(behavior.asConsumer(actor));
        }

        public void unbecome() {
            actor.unbecome();
        }

        /** Hold this message aside; unstashAll() replays held messages first. */
        public void stash(M message) {
            actor.stash(message);
        }

        public void unstashAll() {
            actor.unstashAll();
        }

        /** Send yourself a message after a delay. */
        public TimerHandle scheduleOnce(long delayMs, M message) {
            return actor.scheduleOnce(delayMs, message);
        }

        /** Send yourself a message every period until cancelled. */
        public TimerHandle schedulePeriodic(long periodMs, M message) {
            return actor.schedulePeriodic(periodMs, message);
        }

        /** Spawn a supervised child; stopped when this actor stops. */
        public <C> ActorRef<C> spawnChild(Actor<C> child) {
            return actor.spawnChild(child);
        }

        public <C> ActorRef<C> spawnChild(String name, Consumer<Behavior<C>> behavior) {
            return actor.spawnChild(FunctionalActor.of(name, behavior));
        }
    }

    Consumer<M> asConsumer(Actor<M> actor) {
        Context<M> context = new Context<>(actor);
        return message -> dispatch(context, message);
    }
}
