package com.rmsftc.cmd2.frp

import com.rmsftc.cmd2.requirements.Token
import java.util.function.BooleanSupplier

/**
 * Kotlin-friendly forms of the [Streams] factories.
 *
 * The Java factories take the action first and requirements as a trailing
 * vararg — `Streams.run(Runnable, Token...)` — so from Kotlin the natural
 * trailing-lambda form cannot also name requirements:
 * `Streams.run(shooter) { ... }` does not compile, because the lambda is
 * not the last parameter. These helpers put the vararg first and the
 * lambda last, so both work:
 *
 * ```
 * runStream(shooter) { shooter.spinUp() }
 * runOnceStream { intake.open() }
 * runEndStream(intake, action = { intake.run() }) { intake.stop() }
 * ```
 */

/** Runs [action] every tick, forever (until interrupted). See [Streams.run]. */
fun runStream(vararg requirements: Token, action: () -> Unit): Stream<Boolean> =
    Streams.run(Runnable { action() }, *requirements)

/** Runs [action] once, then finishes. See [Streams.runOnce]. */
fun runOnceStream(vararg requirements: Token, action: () -> Unit): Stream<Boolean> =
    Streams.runOnce(Runnable { action() }, *requirements)

/**
 * Runs [action] every tick; [end] on stop. See [Streams.runEnd].
 * Name the [action] argument: `runEndStream(arm, action = { ... }) { ... }`.
 */
fun runEndStream(
    vararg requirements: Token,
    action: () -> Unit,
    end: () -> Unit
): Stream<Boolean> =
    Streams.runEnd(Runnable { action() }, Runnable { end() }, *requirements)

/**
 * Runs [start] once, then idles until interrupted; [end] on stop.
 * See [Streams.startEnd]. Name the [start] argument:
 * `startEndStream(start = { ... }) { ... }`.
 */
fun startEndStream(
    vararg requirements: Token,
    start: () -> Unit,
    end: () -> Unit
): Stream<Boolean> =
    Streams.startEnd(Runnable { start() }, Runnable { end() }, *requirements)

/** Does nothing and never finishes, claiming [requirements]. See [Streams.idle]. */
fun idleStream(vararg requirements: Token): Stream<Boolean> =
    Streams.idle(*requirements)

/** Runs [action] every tick until [done] is true, then finishes. See [Streams.runUntil]. */
fun runUntilStream(
    vararg requirements: Token,
    done: () -> Boolean,
    action: () -> Unit
): Stream<Boolean> =
    Streams.runUntil(Runnable { action() }, BooleanSupplier { done() }, *requirements)

/** Runs [action] every tick for [millis] ms, then finishes. See [Streams.runFor]. */
fun runForStream(
    millis: Long,
    vararg requirements: Token,
    action: () -> Unit
): Stream<Boolean> =
    Streams.runFor(Runnable { action() }, millis, *requirements)

/** Waits [seconds] seconds, then finishes. See [Streams.waitSeconds]. */
fun waitSecondsStream(seconds: Double): Stream<Boolean> =
    Streams.waitSeconds(seconds)

/**
 * Boolean combination of two boolean streams, recomputed each tick:
 * `atSpeed and triggerHeld`. See [Streams.and].
 */
infix fun Stream<Boolean>.and(other: Stream<Boolean>): Stream<Boolean> =
    Streams.and(this, other)

/** See [Streams.or]: `atSpeed or timedOut`. */
infix fun Stream<Boolean>.or(other: Stream<Boolean>): Stream<Boolean> =
    Streams.or(this, other)

/** See [Streams.xor]: exactly one of the two. */
infix fun Stream<Boolean>.xor(other: Stream<Boolean>): Stream<Boolean> =
    Streams.xor(this, other)

/** The opposite of this boolean stream, each tick: `!atSpeed`. See [Streams.not]. */
operator fun Stream<Boolean>.not(): Stream<Boolean> =
    Streams.not(this)
