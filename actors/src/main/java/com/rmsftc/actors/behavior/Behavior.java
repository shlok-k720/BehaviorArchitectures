package com.rmsftc.actors.behavior;

import com.rmsftc.actors.core.Actor;
import com.rmsftc.actors.core.ActorRef;
import com.rmsftc.actors.core.Validate;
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
 *     .on(Stop.class, () -&gt; motor.setPower(0)));
 * </pre>
 *
 * Pick the handler shape that fits: {@code (ctx, msg)} for the full actor
 * powers, {@code msg} alone when only the message matters, or a plain
 * {@link Runnable} for messages that carry no data worth reading.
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
        Validate.requireNonNull("type", type,
                "pass the message class to handle, e.g. on(Stop.class, ...)");
        Validate.requireNonNull("handler", handler,
                "pass a handler for " + type.getSimpleName()
                        + ", e.g. on(" + type.getSimpleName() + ".class, (ctx, msg) -> ...)");
        handlers.put(type, handler);
        return this;
    }

    /** Handles {@code type} when only the message matters, not the context. */
    public <T extends M> Behavior<M> on(Class<T> type, Consumer<T> handler) {
        Validate.requireNonNull("handler", handler,
                "pass a handler taking the message, e.g. on(SpinUp.class, msg -> ...)");
        return on(type, (ctx, msg) -> handler.accept(msg));
    }

    /**
     * Handles {@code type} with a plain action, for messages that carry
     * no data worth reading: {@code on(Stop.class, () -> motor.setPower(0))}.
     */
    public <T extends M> Behavior<M> on(Class<T> type, Runnable handler) {
        Validate.requireNonNull("handler", handler,
                "pass an action to run, e.g. on(Stop.class, () -> motor.setPower(0))");
        return on(type, (ctx, msg) -> handler.run());
    }

    /** Handles messages with no specific handler. Default: dead letter. */
    public Behavior<M> otherwise(BiConsumer<Context<M>, M> handler) {
        Validate.requireNonNull("handler", handler,
                "pass a fallback handler, e.g. otherwise((ctx, msg) -> ...)");
        this.fallback = handler;
        return this;
    }

    /** Fallback when only the message matters, not the context. */
    public Behavior<M> otherwise(Consumer<M> handler) {
        Validate.requireNonNull("handler", handler,
                "pass a fallback handler taking the message, e.g. otherwise(msg -> ...)");
        return otherwise((ctx, msg) -> handler.accept(msg));
    }

    /** Fallback as a plain action, ignoring which message arrived. */
    public Behavior<M> otherwise(Runnable handler) {
        Validate.requireNonNull("handler", handler,
                "pass a fallback action, e.g. otherwise(() -> log(\"unhandled\"))");
        return otherwise((ctx, msg) -> handler.run());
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
            Validate.requireNonNull("behavior", behavior,
                    "pass the behavior to switch to, e.g. become(Behavior.create()...)");
            actor.become(behavior.asConsumer(actor));
        }

        /** Switch state, remembering the previous behavior for unbecome(). */
        public void becomeStacked(Behavior<M> behavior) {
            Validate.requireNonNull("behavior", behavior,
                    "pass the behavior to stack, e.g. becomeStacked(Behavior.create()...)");
            actor.becomeStacked(behavior.asConsumer(actor));
        }

        public void unbecome() {
            actor.unbecome();
        }

        /** Hold this message aside; unstashAll() replays held messages first. */
        public void stash(M message) {
            Validate.requireNonNull("message", message,
                    "stash the message you are handling, e.g. stash(msg)");
            actor.stash(message);
        }

        public void unstashAll() {
            actor.unstashAll();
        }

        /** Send yourself a message after a delay. */
        public TimerHandle scheduleOnce(long delayMs, M message) {
            Validate.requireNonNegative("delayMs", delayMs,
                    "pass 0 to fire on the next tick or a positive delay in milliseconds");
            Validate.requireNonNull("message", message,
                    "pass the message to send yourself, e.g. scheduleOnce(500, new Tick())");
            return actor.scheduleOnce(delayMs, message);
        }

        /** Send yourself a message every period until cancelled. */
        public TimerHandle schedulePeriodic(long periodMs, M message) {
            Validate.requirePositive("periodMs", periodMs,
                    "pass a positive period in milliseconds, e.g. schedulePeriodic(100, new Tick())");
            Validate.requireNonNull("message", message,
                    "pass the message to send yourself, e.g. schedulePeriodic(100, new Tick())");
            return actor.schedulePeriodic(periodMs, message);
        }

        /** Spawn a supervised child; stopped when this actor stops. */
        public <C> ActorRef<C> spawnChild(Actor<C> child) {
            Validate.requireNonNull("child", child,
                    "pass the child actor to spawn, e.g. spawnChild(new IntakeActor())");
            return actor.spawnChild(child);
        }

        public <C> ActorRef<C> spawnChild(String name, Consumer<Behavior<C>> behavior) {
            Validate.requireName("name", name);
            Validate.requireNonNull("behavior", behavior,
                    "pass a behavior table for the child, e.g. spawnChild(\"intake\", b -> b.on(...))");
            return actor.spawnChild(FunctionalActor.of(name, behavior));
        }
    }

    Consumer<M> asConsumer(Actor<M> actor) {
        Context<M> context = new Context<>(actor);
        return message -> dispatch(context, message);
    }
}
