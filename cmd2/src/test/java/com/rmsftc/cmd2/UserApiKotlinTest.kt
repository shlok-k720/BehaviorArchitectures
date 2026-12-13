package com.rmsftc.cmd2

import com.rmsftc.cmd2.dsl.AutoScript
import com.rmsftc.cmd2.dsl.VerbRegistry
import com.rmsftc.cmd2.dsl.autoScript
import com.rmsftc.cmd2.dsl.deadlineBlock
import com.rmsftc.cmd2.dsl.eitherBlock
import com.rmsftc.cmd2.dsl.parallelBlock
import com.rmsftc.cmd2.dsl.raceBlock
import com.rmsftc.cmd2.dsl.repeatUntilBlock
import com.rmsftc.cmd2.dsl.timeoutBlock
import com.rmsftc.cmd2.frp.Stream
import com.rmsftc.cmd2.frp.Streams
import com.rmsftc.cmd2.frp.and
import com.rmsftc.cmd2.frp.not
import com.rmsftc.cmd2.frp.or
import com.rmsftc.cmd2.frp.runForStream
import com.rmsftc.cmd2.frp.runOnceStream
import com.rmsftc.cmd2.frp.runUntilStream
import com.rmsftc.cmd2.frp.waitSecondsStream
import com.rmsftc.cmd2.frp.xor
import com.rmsftc.cmd2.requirements.Subsystem
import com.rmsftc.cmd2.requirements.Token
import com.rmsftc.cmd2.scheduler.Scheduler
import com.rmsftc.cmd2.trigger.Trigger
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/** Kotlin call-site tests for the user-API pass. */
class UserApiKotlinTest {
    private val scheduler: Scheduler get() = Scheduler.getInstance()

    @BeforeEach
    fun setUp() {
        scheduler.reset()
    }

    private fun ticks(n: Int) {
        repeat(n) { scheduler.execute() }
    }

    @Test
    fun covariantChainKeepsStreamTypeInKotlin() {
        val shooter = Token.of("shooterKt")
        var runs = 0
        val spin: Stream<Boolean> = Streams.run(Runnable { runs++ })
            .withName("spinup")
            .withPriority(5)
            .requiring(shooter)
        assertEquals("spinup", spin.name)
        assertTrue(spin.requirements.contains(shooter))
        scheduler.schedule(spin)
        ticks(2)
        assertEquals(2, runs)
        scheduler.cancel(spin)
    }

    @Test
    fun parallelBlockReallyRunsInParallel() {
        var done = 0
        val script = autoScript {
            parallelBlock {
                step(Streams.waitMs(80))
                step(Streams.waitMs(80))
            }
            runOnce { done++ }
        }
        val start = System.currentTimeMillis()
        scheduler.schedule(script)
        while (script.isScheduled && System.currentTimeMillis() - start < 2_000) {
            scheduler.execute()
            Thread.sleep(2)
        }
        val elapsed = System.currentTimeMillis() - start
        assertEquals(1, done)
        // Parallel: ~80 ms. If the steps had leaked into the outer
        // sequence (the old parallel { } trap) this would take ~160 ms.
        assertTrue(elapsed < 140, "parallelBlock took ${elapsed}ms, expected ~80ms")
    }

    @Test
    fun otherBlockFormsNestCorrectly() {
        var count = 0
        val script = autoScript {
            raceBlock {
                runOnce { count++ }
                step(Streams.waitMs(10_000))
            }
            deadlineBlock(runOnceStream { count++ }) {
                step(Streams.waitMs(10_000))
            }
            timeoutBlock(0) {
                step(Streams.idle())
            }
            eitherBlock({ true }, { runOnce { count++ } }, { runOnce { count += 100 } })
        }
        scheduler.schedule(script)
        ticks(12)
        assertEquals(3, count)
        assertFalse(script.isScheduled)
    }

    @Test
    fun repeatUntilBlockRepeatsInnerSteps() {
        var count = 0
        val script = autoScript {
            repeatUntilBlock({ count >= 3 }) {
                runOnce { count++ }
            }
        }
        scheduler.schedule(script)
        ticks(12)
        assertEquals(3, count)
    }

    @Test
    fun onTrueFreshAndUntilTrueInKotlin() {
        var on = false
        var built = 0
        var ran = 0
        Trigger { on }.onTrueFresh {
            built++
            Streams.runOnce(Runnable { ran++ })
        }
        ticks(1)
        on = true
        ticks(2)
        on = false
        ticks(1)
        on = true
        ticks(2)
        assertEquals(2, built)
        assertEquals(2, ran)

        var done = false
        var runs = 0
        val command = Streams.run(Runnable { runs++ }).untilTrue { done }
        scheduler.schedule(command)
        ticks(2)
        done = true
        ticks(2)
        assertFalse(command.isScheduled)
        assertTrue(runs >= 2)
    }

    @Test
    fun subsystemFactoriesAutoRequireInKotlin() {
        class Intake : Subsystem("intakeKt") {
            var runs = 0
            fun intake(): Stream<Boolean> = run { runs++ }
            fun eject(): Stream<Boolean> = runOnce { runs++ }
            fun spinUntil(): Stream<Boolean> = runUntil(Runnable { runs++ }) { runs >= 2 }
        }
        val intake = Intake()
        val run = intake.intake()
        assertTrue(run.requirements.contains(intake))
        assertTrue(intake.eject().requirements.contains(intake))
        assertTrue(intake.spinUntil().requirements.contains(intake))
        scheduler.schedule(run)
        ticks(2)
        assertEquals(2, intake.runs)
        scheduler.cancel(run)
    }

    @Test
    fun booleanInfixCombinators() {
        val a = Streams.constant(true)
        val b = Streams.constant(false)
        assertFalse((a and b).get())
        assertTrue((a or b).get())
        assertTrue((a xor b).get())
        assertFalse((!a).get())
    }

    @Test
    fun autoScriptWithVerbsInKotlin() {
        var rpm = 0
        var shots = 0
        val verbs = VerbRegistry()
            .registerInt("spinup") { value ->
                rpm = value
                Streams.none()
            }
            .registerNoArgs("shoot") {
                shots++
                Streams.none()
            }
        val script = autoScript(verbs) {
            verb("spinup", "2800")
            parallelBlock {
                verb("shoot")
            }
            verb("shoot")
        }
        scheduler.schedule(script)
        ticks(8)
        assertEquals(2800, rpm)
        assertEquals(2, shots)

        // The fluent Java entry works from Kotlin too.
        val fluent = AutoScript.using(verbs).verb("shoot").build()
        scheduler.schedule(fluent)
        ticks(3)
        assertEquals(3, shots)
    }

    @Test
    fun runUntilAndRunForHelpers() {
        var runs = 0
        val until = runUntilStream(done = { runs >= 3 }) { runs++ }
        scheduler.schedule(until)
        ticks(5)
        assertEquals(3, runs)

        var timed = 0
        val forZero = runForStream(0) { timed++ }
        scheduler.schedule(forZero)
        ticks(3)
        assertEquals(1, timed)

        var after = 0
        scheduler.schedule(waitSecondsStream(0.0).andThen(runOnceStream { after++ }))
        ticks(4)
        assertEquals(1, after)
    }
}
