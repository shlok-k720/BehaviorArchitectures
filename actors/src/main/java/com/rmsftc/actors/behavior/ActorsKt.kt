package com.rmsftc.actors.behavior

import com.rmsftc.actors.core.ActorRef
import com.rmsftc.actors.core.Actors

/**
 * Kotlin actor DSL:
 * ```
 * val shooter = actor<ShooterMessage>("shooter") {
 *     onMessage<ShooterMessage, SpinUp> { msg -> motor.velocity = msg.velocity }
 *     onMessage<ShooterMessage, Stop> { motor.power = 0.0 }
 * }
 * ```
 * Inside a handler, `this` is the Behavior.Context (become, stash,
 * timers, spawnChild, self). Both type arguments are required:
 * Kotlin has no partial type arguments, so the actor's message type
 * cannot be inferred from the receiver once the subtype is named
 * explicitly. (A single-argument form via receiver variance was
 * tried and rejected: it narrows the handler's Context to the
 * subtype, which silently breaks `become { onMessage<...> }`
 * nesting — handlers register on the outer behavior instead.)
 */
fun <M> actor(name: String, build: Behavior<M>.() -> Unit): ActorRef<M> =
    Actors.spawn(name) { behavior -> behavior.build() }

/** Handles messages of type [T] on an actor accepting [M]. */
inline fun <M, reified T : M> Behavior<M>.onMessage(
    crossinline handler: Behavior.Context<M>.(T) -> Unit
): Behavior<M> = on(T::class.java) { ctx, msg -> ctx.handler(msg) }

fun <M> Behavior<M>.otherwise(handler: Behavior.Context<M>.(M) -> Unit): Behavior<M> =
    otherwise { ctx, msg -> ctx.handler(msg) }

/** Switch state with a handler table: `become { onMessage<ShooterMessage, Stop> { } }`. */
fun <M> Behavior.Context<M>.become(build: Behavior<M>.() -> Unit) {
    become(Behavior.create<M>().apply(build))
}

/** Switch state, remembering the previous behavior for unbecome(). */
fun <M> Behavior.Context<M>.becomeStacked(build: Behavior<M>.() -> Unit) {
    becomeStacked(Behavior.create<M>().apply(build))
}
