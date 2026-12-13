package com.rmsftc.actors.behavior

import com.rmsftc.actors.core.ActorRef
import com.rmsftc.actors.core.Actors
import com.rmsftc.actors.core.Validate
import java.util.function.BiConsumer

/**
 * Builds a [Behavior] handler table for messages of type [M].
 *
 * The builder carries [M] in its own type, so handlers name only the
 * message subtype — one type argument, even nested inside
 * become/becomeStacked:
 * ```
 * actor<ShooterMessage>("shooter") {
 *     onMessage<SpinUp> { msg -> motor.velocity = msg.velocity }
 *     onMessage<Stop> {
 *         becomeStacked {
 *             onMessage<SpinUp> { /* ignored while stopped */ }
 *         }
 *     }
 * }
 * ```
 * Inside a handler, `this` is the [Behavior.Context] (become, stash,
 * timers, spawnChild, self).
 */
class BehaviorBuilder<M> internal constructor(
    @PublishedApi internal val behavior: Behavior<M>
) {
    internal constructor() : this(Behavior.create())

    /** Handles messages of type [T] (subclasses included). */
    inline fun <reified T : M> onMessage(
        crossinline handler: Behavior.Context<M>.(T) -> Unit
    ): BehaviorBuilder<M> {
        behavior.on(T::class.java) { ctx, msg -> ctx.handler(msg) }
        return this
    }

    /**
     * Old two-argument form, kept so existing code still compiles.
     * Prefer the single-argument [onMessage]: the builder already
     * knows the actor's message type.
     */
    @Deprecated(
        "Name only the message subtype: onMessage<SpinUp> { ... }. " +
            "The builder already carries the actor's message type.",
        level = DeprecationLevel.WARNING
    )
    @JvmName("onMessageLegacy")
    inline fun <X, reified T : X> onMessage(
        crossinline handler: Behavior.Context<X>.(T) -> Unit
    ): BehaviorBuilder<M> {
        @Suppress("UNCHECKED_CAST")
        behavior.on(T::class.java as Class<out M>) { ctx, msg ->
            (ctx as Behavior.Context<X>).handler(msg as T)
        }
        return this
    }

    /** Handles messages with no specific handler. Default: dead letter. */
    fun otherwise(handler: Behavior.Context<M>.(M) -> Unit): BehaviorBuilder<M> {
        behavior.otherwise { ctx, msg -> ctx.handler(msg) }
        return this
    }

    /** Java-style registration, for mixing both styles in one table. */
    fun <T : M> on(type: Class<T>, handler: BiConsumer<Behavior.Context<M>, T>): BehaviorBuilder<M> {
        behavior.on(type, handler)
        return this
    }

    // No Consumer<T> member here: a trailing lambda would be ambiguous
    // with the Runnable form below, and onMessage<T> { msg -> ... }
    // already covers "only the message matters" in Kotlin. The Java
    // Behavior.on(Class, Consumer) overload still exists for Java.

    /** Handles [type] with a plain action: `on(Stop::class.java) { motor.power = 0.0 }`. */
    fun <T : M> on(type: Class<T>, handler: Runnable): BehaviorBuilder<M> {
        behavior.on(type, handler)
        return this
    }

    /** The finished handler table. */
    fun toBehavior(): Behavior<M> = behavior
}

/**
 * Kotlin actor DSL — spawns the actor into the shared [Actors] system:
 * ```
 * val shooter = actor<ShooterMessage>("shooter") {
 *     onMessage<SpinUp> { msg -> motor.velocity = msg.velocity }
 *     onMessage<Stop> { motor.power = 0.0 }
 * }
 * ```
 */
fun <M> actor(name: String, build: BehaviorBuilder<M>.() -> Unit): ActorRef<M> {
    Validate.requireName("name", name)
    return Actors.spawn(name, behavior(build))
}

/**
 * A standalone handler table, to reuse across actors or hand to
 * [Actors.spawn] / become later:
 * ```
 * val spinning = behavior<ShooterMessage> {
 *     onMessage<Stop> { unbecome() }
 * }
 * ```
 */
fun <M> behavior(build: BehaviorBuilder<M>.() -> Unit): Behavior<M> =
    BehaviorBuilder<M>().apply(build).toBehavior()

/**
 * Old two-argument form on a raw [Behavior], kept so existing code
 * still compiles. Prefer building tables with [behavior] and the
 * single-argument `onMessage<SpinUp> { ... }`.
 */
@Deprecated(
    "Build the table with behavior<Msg> { onMessage<SpinUp> { ... } } instead; " +
        "only the message subtype needs naming there.",
    level = DeprecationLevel.WARNING
)
inline fun <M, reified T : M> Behavior<M>.onMessage(
    crossinline handler: Behavior.Context<M>.(T) -> Unit
): Behavior<M> = on(T::class.java) { ctx, msg -> ctx.handler(msg) }

/** Fallback handler on a raw [Behavior]; see [behavior] for the DSL form. */
fun <M> Behavior<M>.otherwise(handler: Behavior.Context<M>.(M) -> Unit): Behavior<M> =
    otherwise { ctx, msg -> ctx.handler(msg) }

/** Switch state with a handler table: `become { onMessage<Stop> { } }`. */
fun <M> Behavior.Context<M>.become(build: BehaviorBuilder<M>.() -> Unit) {
    become(behavior(build))
}

/** Switch state, remembering the previous behavior for unbecome(). */
fun <M> Behavior.Context<M>.becomeStacked(build: BehaviorBuilder<M>.() -> Unit) {
    becomeStacked(behavior(build))
}

/**
 * Spawn a supervised child from a handler table; stopped with this
 * actor. Named apart from the Java spawnChild(name, Consumer) member:
 * with the same name the member wins overload resolution and the
 * lambda's onMessage calls would register on the outer builder.
 */
fun <C> Behavior.Context<*>.spawnChildBehavior(
    name: String,
    build: BehaviorBuilder<C>.() -> Unit
): ActorRef<C> {
    Validate.requireName("name", name)
    return spawnChild(FunctionalActor.of(name, behavior(build)))
}
