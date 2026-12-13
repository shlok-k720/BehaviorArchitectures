package com.rmsftc.cmd2.dsl

import com.rmsftc.cmd2.command.Command
import com.rmsftc.cmd2.frp.Stream
import java.util.function.BooleanSupplier

/**
 * Kotlin receiver-lambda form of [AutoScript]:
 *
 * ```
 * val auto = autoScript {
 *     runOnce { intake.open() }
 *     parallelBlock {
 *         step(shooter.spinUp())
 *         step(drive.toGarden())
 *     }
 *     step(shooter.shootAll())
 * }
 * ```
 *
 * Inside a block, steps go to that block's script — use the `*Block`
 * forms ([parallelBlock], [raceBlock], [deadlineBlock],
 * [timeoutBlock], [repeatUntilBlock], [eitherBlock]) for nesting.
 */
fun autoScript(block: AutoScript.() -> Unit): Stream<Boolean> =
    AutoScript.script { it.block() }

/**
 * Like [autoScript], with a verb registry bound so steps can be added
 * by name: `verb("spinup", "2800")`. Typed verbs are validated as each
 * step is added.
 */
fun autoScript(verbs: VerbRegistry, block: AutoScript.() -> Unit): Stream<Boolean> =
    AutoScript.script(verbs) { it.block() }

/** Adds a step; streams are commands, so both work here. */
operator fun AutoScript.plusAssign(command: Command) {
    step(command)
}

/**
 * Adds a parallel step whose steps are written with this script as the
 * receiver:
 *
 * ```
 * autoScript {
 *     parallelBlock {
 *         runOnce { a() }   // goes into the parallel group
 *         runOnce { b() }
 *     }
 * }
 * ```
 *
 * Why not plain `parallel { }`? [AutoScript.parallel] takes a Java
 * `Consumer<AutoScript>`, so in Kotlin the lambda's receiver stays the
 * *outer* script and steps written inside silently land in the outer
 * sequence instead of the parallel group (the group's own script gets
 * nothing). `parallelBlock` is the form that does what it looks like.
 * The Java `parallel(Consumer)` method is unchanged for Java callers.
 */
fun AutoScript.parallelBlock(block: AutoScript.() -> Unit): AutoScript =
    parallel { it.block() }

/** Race form of [parallelBlock]: finishes when the first step does. */
fun AutoScript.raceBlock(block: AutoScript.() -> Unit): AutoScript =
    race { it.block() }

/** Deadline form of [parallelBlock]: finishes when [deadline] does. */
fun AutoScript.deadlineBlock(deadline: Command, block: AutoScript.() -> Unit): AutoScript =
    deadline(deadline) { it.block() }

/** Timeout form of [parallelBlock]: interrupts the block after [millis]. */
fun AutoScript.timeoutBlock(millis: Long, block: AutoScript.() -> Unit): AutoScript =
    timeout(millis) { it.block() }

/** Repeat form of [parallelBlock]: repeats the block until [done]. */
fun AutoScript.repeatUntilBlock(done: () -> Boolean, block: AutoScript.() -> Unit): AutoScript =
    repeatUntil(BooleanSupplier { done() }) { it.block() }

/** Branch form of [parallelBlock]: picks a branch when the step starts. */
fun AutoScript.eitherBlock(
    condition: () -> Boolean,
    onTrue: AutoScript.() -> Unit,
    onFalse: AutoScript.() -> Unit
): AutoScript =
    either(BooleanSupplier { condition() }, { it.onTrue() }, { it.onFalse() })
