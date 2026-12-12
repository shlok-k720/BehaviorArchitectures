package com.rmsftc.actors.behavior

import com.rmsftc.actors.core.ActorRef
import com.rmsftc.actors.core.Actors

/**
 * Kotlin actor DSL:
 * ```
 * val shooter = actor<ShooterMessage>("shooter") {
 *     on<SpinUp> { msg -> motor.velocity = msg.velocity }
 *     on<Stop> { motor.power = 0.0 }
 * }
 * ```
 * Inside a handler, `this` is the Behavior.Context (become, stash,
 * timers, spawnChild, self).
 */
fun <M> actor(name: String, build: Behavior<M>.() -> Unit): ActorRef<M> =
    Actors.spawn(name) { behavior -> behavior.build() }

inline fun <M, reified T : M> Behavior<M>.on(
    crossinline handler: Behavior.Context<M>.(T) -> Unit
): Behavior<M> = on(T::class.java) { ctx, msg -> ctx.handler(msg) }

fun <M> Behavior<M>.otherwise(handler: Behavior.Context<M>.(M) -> Unit): Behavior<M> =
    otherwise { ctx, msg -> ctx.handler(msg) }
