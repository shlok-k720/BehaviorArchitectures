package com.rmsftc.cmd1.cmd

import com.rmsftc.cmd1.EndCondition
import com.rmsftc.cmd1.Status
import com.rmsftc.utils.Clock

/**
 * Finishes after [durationMillis] milliseconds have elapsed. The clock is a
 * nanosecond [Clock] so tests can drive it with a fake clock instead of
 * sleeping; it defaults to `System.nanoTime()`.
 *
 * Plain milliseconds, not `java.time.Duration`: `Duration` is API 26+ on
 * Android and this library targets minSdk 24.
 */
class WaitCommand @JvmOverloads constructor(
    durationMillis: Long,
    private val clock: Clock = Clock.SYSTEM
) : Command() {
    private val durationNanos: Long = durationMillis * 1_000_000L

    private var startNanos: Long = 0
    private var suspendedAtNanos: Long = 0

    override fun start() {
        startNanos = clock.nowNanos()
        suspendedAtNanos = 0
    }

    override fun loop() {
        if (suspendedAtNanos != 0L) {
            // Time spent suspended does not count toward the wait.
            startNanos += clock.nowNanos() - suspendedAtNanos
            suspendedAtNanos = 0
        }
    }

    override fun status(): Status =
        Status.of(clock.nowNanos() - startNanos < durationNanos)

    override fun end(condition: EndCondition) {
        if (condition == EndCondition.SUSPENDED) {
            suspendedAtNanos = clock.nowNanos()
        }
    }
}
