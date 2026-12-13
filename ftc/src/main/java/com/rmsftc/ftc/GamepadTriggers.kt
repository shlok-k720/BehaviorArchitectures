package com.rmsftc.ftc

import com.qualcomm.robotcore.hardware.Gamepad
import com.rmsftc.cmd1.scheduler.IScheduler
import com.rmsftc.cmd1.trigger.Trigger
import com.rmsftc.utils.Clock
import java.util.function.BooleanSupplier
import java.util.function.DoubleSupplier
import com.rmsftc.cmd2.trigger.Trigger as StreamTrigger

/**
 * cmd1 [Trigger]s over one FTC [Gamepad]'s buttons and analog triggers.
 * Get one from [ArchitectureManager.gamepadTriggers] (or
 * `gamepad1Triggers()` / `gamepad2Triggers()` in an
 * [ArchitecturalOpMode]); bindings schedule on the manager's scheduler,
 * which [ArchitectureManager.tickAll] polls once per loop.
 *
 * ```
 * // Java
 * gamepad1Triggers().getA()
 *         .onTrue(Commands.runOnce(() -> intake.start(), "intake"));
 * gamepad1Triggers().leftTrigger(0.5)
 *         .whileTrue(Commands.run(() -> shooter.spin(), "shooter"));
 * // Kotlin
 * gamepad1Triggers().a.onTrue(Commands.runOnce(Runnable { intake.start() }, "intake"))
 * ```
 *
 * Each button accessor returns the same [Trigger] every time, so bindings
 * accumulate on one trigger per button. Analog accessors cache per
 * threshold. The conditions read the [Gamepad]'s public fields
 * (`gamepad.a`, `gamepad.left_trigger`, ...) at poll time, so they always
 * see the latest values the framework wrote.
 */
class GamepadTriggers internal constructor(
    private val gamepad: Gamepad,
    private val scheduler: IScheduler,
    private val clock: Clock
) {
    private fun button(condition: BooleanSupplier): Trigger =
        Trigger(condition, scheduler, clock)

    /** The A button (`gamepad.a`; Cross on a PlayStation pad). */
    val a: Trigger by lazy { button(BooleanSupplier { gamepad.a }) }

    /** The B button (`gamepad.b`; Circle on a PlayStation pad). */
    val b: Trigger by lazy { button(BooleanSupplier { gamepad.b }) }

    /** The X button (`gamepad.x`; Square on a PlayStation pad). */
    val x: Trigger by lazy { button(BooleanSupplier { gamepad.x }) }

    /** The Y button (`gamepad.y`; Triangle on a PlayStation pad). */
    val y: Trigger by lazy { button(BooleanSupplier { gamepad.y }) }

    /** D-pad up (`gamepad.dpad_up`). */
    val dpadUp: Trigger by lazy { button(BooleanSupplier { gamepad.dpad_up }) }

    /** D-pad down (`gamepad.dpad_down`). */
    val dpadDown: Trigger by lazy { button(BooleanSupplier { gamepad.dpad_down }) }

    /** D-pad left (`gamepad.dpad_left`). */
    val dpadLeft: Trigger by lazy { button(BooleanSupplier { gamepad.dpad_left }) }

    /** D-pad right (`gamepad.dpad_right`). */
    val dpadRight: Trigger by lazy { button(BooleanSupplier { gamepad.dpad_right }) }

    /** The left bumper (`gamepad.left_bumper`). */
    val leftBumper: Trigger by lazy { button(BooleanSupplier { gamepad.left_bumper }) }

    /** The right bumper (`gamepad.right_bumper`). */
    val rightBumper: Trigger by lazy { button(BooleanSupplier { gamepad.right_bumper }) }

    /** The left stick button (`gamepad.left_stick_button`). */
    val leftStickButton: Trigger by lazy { button(BooleanSupplier { gamepad.left_stick_button }) }

    /** The right stick button (`gamepad.right_stick_button`). */
    val rightStickButton: Trigger by lazy { button(BooleanSupplier { gamepad.right_stick_button }) }

    /** The start button (`gamepad.start`; Options on a PlayStation pad). */
    val start: Trigger by lazy { button(BooleanSupplier { gamepad.start }) }

    /** The back button (`gamepad.back`; Share on a PlayStation pad). */
    val back: Trigger by lazy { button(BooleanSupplier { gamepad.back }) }

    /** The guide button (`gamepad.guide`; PS on a PlayStation pad). */
    val guide: Trigger by lazy { button(BooleanSupplier { gamepad.guide }) }

    /**
     * The left analog trigger pressed past the gamepad's own trigger
     * threshold (`gamepad.left_trigger_pressed`, set by
     * `gamepad.setTriggerThreshold(...)`). For a threshold of your own,
     * use [leftTrigger].
     */
    val leftTriggerPressed: Trigger by lazy {
        button(BooleanSupplier { gamepad.left_trigger_pressed })
    }

    /** The right analog trigger past the gamepad's own threshold. See [leftTriggerPressed]. */
    val rightTriggerPressed: Trigger by lazy {
        button(BooleanSupplier { gamepad.right_trigger_pressed })
    }

    private val leftTriggerCache = HashMap<Double, Trigger>()
    private val rightTriggerCache = HashMap<Double, Trigger>()

    /**
     * True while the left analog trigger axis (`gamepad.left_trigger`,
     * 0..1) is greater than [threshold]. The same trigger is returned for
     * the same threshold.
     */
    @JvmOverloads
    fun leftTrigger(threshold: Double = DEFAULT_TRIGGER_THRESHOLD): Trigger {
        requireTriggerThreshold("leftTrigger", threshold)
        return leftTriggerCache.getOrPut(threshold) {
            button(BooleanSupplier { gamepad.left_trigger > threshold })
        }
    }

    /** True while the right analog trigger axis is greater than [threshold]. See [leftTrigger]. */
    @JvmOverloads
    fun rightTrigger(threshold: Double = DEFAULT_TRIGGER_THRESHOLD): Trigger {
        requireTriggerThreshold("rightTrigger", threshold)
        return rightTriggerCache.getOrPut(threshold) {
            button(BooleanSupplier { gamepad.right_trigger > threshold })
        }
    }

    /**
     * True while [axis] (for example `() -> gamepad.left_stick_y`) is
     * greater than [threshold]. A new trigger each call; keep the returned
     * trigger if you bind more than once. For stick directions, remember
     * FTC stick Y is negative when pushed up: "left stick up past half"
     * is `axisLessThan(() -> gamepad.left_stick_y, -0.5)`.
     */
    fun axisGreaterThan(axis: DoubleSupplier, threshold: Double): Trigger {
        requireAxisThreshold("axisGreaterThan", threshold)
        return button(BooleanSupplier { axis.asDouble > threshold })
    }

    /** True while [axis] is less than [threshold]. See [axisGreaterThan]. */
    fun axisLessThan(axis: DoubleSupplier, threshold: Double): Trigger {
        requireAxisThreshold("axisLessThan", threshold)
        return button(BooleanSupplier { axis.asDouble < threshold })
    }

    companion object {
        /** The default analog-trigger threshold: pressed more than halfway. */
        const val DEFAULT_TRIGGER_THRESHOLD: Double = 0.5
    }
}

/**
 * The cmd2 (stream) twin of [GamepadTriggers]: same buttons and analog
 * thresholds, but each accessor returns a cmd2 trigger that schedules
 * streams on the shared stream scheduler (polled by
 * [ArchitectureManager.tickAll]). Get one from
 * [ArchitectureManager.gamepadStreamTriggers] (or
 * `gamepad1StreamTriggers()` / `gamepad2StreamTriggers()` in an
 * [ArchitecturalOpMode]).
 *
 * ```
 * // Java
 * gamepad1StreamTriggers().getA()
 *         .onTrue(Streams.runOnce(() -> intake.start()));
 * gamepad1StreamTriggers().rightTrigger(0.5)
 *         .whileTrue(Streams.run(() -> shooter.spin()));
 * ```
 *
 * Each button accessor returns the same trigger every time; analog
 * accessors cache per threshold.
 */
class GamepadStreamTriggers internal constructor(
    private val gamepad: Gamepad
) {
    private fun button(condition: BooleanSupplier): StreamTrigger =
        StreamTrigger(condition)

    /** The A button (`gamepad.a`; Cross on a PlayStation pad). */
    val a: StreamTrigger by lazy { button(BooleanSupplier { gamepad.a }) }

    /** The B button (`gamepad.b`; Circle on a PlayStation pad). */
    val b: StreamTrigger by lazy { button(BooleanSupplier { gamepad.b }) }

    /** The X button (`gamepad.x`; Square on a PlayStation pad). */
    val x: StreamTrigger by lazy { button(BooleanSupplier { gamepad.x }) }

    /** The Y button (`gamepad.y`; Triangle on a PlayStation pad). */
    val y: StreamTrigger by lazy { button(BooleanSupplier { gamepad.y }) }

    /** D-pad up (`gamepad.dpad_up`). */
    val dpadUp: StreamTrigger by lazy { button(BooleanSupplier { gamepad.dpad_up }) }

    /** D-pad down (`gamepad.dpad_down`). */
    val dpadDown: StreamTrigger by lazy { button(BooleanSupplier { gamepad.dpad_down }) }

    /** D-pad left (`gamepad.dpad_left`). */
    val dpadLeft: StreamTrigger by lazy { button(BooleanSupplier { gamepad.dpad_left }) }

    /** D-pad right (`gamepad.dpad_right`). */
    val dpadRight: StreamTrigger by lazy { button(BooleanSupplier { gamepad.dpad_right }) }

    /** The left bumper (`gamepad.left_bumper`). */
    val leftBumper: StreamTrigger by lazy { button(BooleanSupplier { gamepad.left_bumper }) }

    /** The right bumper (`gamepad.right_bumper`). */
    val rightBumper: StreamTrigger by lazy { button(BooleanSupplier { gamepad.right_bumper }) }

    /** The left stick button (`gamepad.left_stick_button`). */
    val leftStickButton: StreamTrigger by lazy {
        button(BooleanSupplier { gamepad.left_stick_button })
    }

    /** The right stick button (`gamepad.right_stick_button`). */
    val rightStickButton: StreamTrigger by lazy {
        button(BooleanSupplier { gamepad.right_stick_button })
    }

    /** The start button (`gamepad.start`; Options on a PlayStation pad). */
    val start: StreamTrigger by lazy { button(BooleanSupplier { gamepad.start }) }

    /** The back button (`gamepad.back`; Share on a PlayStation pad). */
    val back: StreamTrigger by lazy { button(BooleanSupplier { gamepad.back }) }

    /** The guide button (`gamepad.guide`; PS on a PlayStation pad). */
    val guide: StreamTrigger by lazy { button(BooleanSupplier { gamepad.guide }) }

    /** The left analog trigger past the gamepad's own threshold (`gamepad.left_trigger_pressed`). */
    val leftTriggerPressed: StreamTrigger by lazy {
        button(BooleanSupplier { gamepad.left_trigger_pressed })
    }

    /** The right analog trigger past the gamepad's own threshold. See [leftTriggerPressed]. */
    val rightTriggerPressed: StreamTrigger by lazy {
        button(BooleanSupplier { gamepad.right_trigger_pressed })
    }

    private val leftTriggerCache = HashMap<Double, StreamTrigger>()
    private val rightTriggerCache = HashMap<Double, StreamTrigger>()

    /**
     * True while the left analog trigger axis (`gamepad.left_trigger`,
     * 0..1) is greater than [threshold]. The same trigger is returned for
     * the same threshold.
     */
    @JvmOverloads
    fun leftTrigger(threshold: Double = GamepadTriggers.DEFAULT_TRIGGER_THRESHOLD): StreamTrigger {
        requireTriggerThreshold("leftTrigger", threshold)
        return leftTriggerCache.getOrPut(threshold) {
            button(BooleanSupplier { gamepad.left_trigger > threshold })
        }
    }

    /** True while the right analog trigger axis is greater than [threshold]. See [leftTrigger]. */
    @JvmOverloads
    fun rightTrigger(threshold: Double = GamepadTriggers.DEFAULT_TRIGGER_THRESHOLD): StreamTrigger {
        requireTriggerThreshold("rightTrigger", threshold)
        return rightTriggerCache.getOrPut(threshold) {
            button(BooleanSupplier { gamepad.right_trigger > threshold })
        }
    }

    /**
     * True while [axis] is greater than [threshold]. A new trigger each
     * call. See [GamepadTriggers.axisGreaterThan] for stick directions.
     */
    fun axisGreaterThan(axis: DoubleSupplier, threshold: Double): StreamTrigger {
        requireAxisThreshold("axisGreaterThan", threshold)
        return button(BooleanSupplier { axis.asDouble > threshold })
    }

    /** True while [axis] is less than [threshold]. See [axisGreaterThan]. */
    fun axisLessThan(axis: DoubleSupplier, threshold: Double): StreamTrigger {
        requireAxisThreshold("axisLessThan", threshold)
        return button(BooleanSupplier { axis.asDouble < threshold })
    }
}

private fun requireTriggerThreshold(accessor: String, threshold: Double) {
    require(threshold >= 0.0 && threshold <= 1.0) {
        "$accessor threshold must be between 0.0 and 1.0, was $threshold"
    }
}

private fun requireAxisThreshold(accessor: String, threshold: Double) {
    require(threshold >= -1.0 && threshold <= 1.0) {
        "$accessor threshold must be between -1.0 and 1.0, was $threshold"
    }
}
