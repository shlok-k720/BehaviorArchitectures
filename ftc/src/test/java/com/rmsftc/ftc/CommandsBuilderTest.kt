@file:Suppress("DEPRECATION")

package com.rmsftc.ftc

// ArchitectureManager is deprecated for OpMode code (use
// ArchitecturalOpMode delegates); these tests exercise it directly.

import com.rmsftc.cmd1.InterruptionBehavior
import com.rmsftc.cmd1.cmd.Commands
import com.rmsftc.cmd1.scheduler.Scheduler
import com.rmsftc.cmd1.scheduler.SchedulerImpl
import com.rmsftc.utils.Clock
import com.rmsftc.utils.blackboard.Blackboard
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import java.util.function.BooleanSupplier

class CommandsBuilderTest {

    @AfterEach
    fun tearDown() {
        // Default managers share Scheduler.instance: leave it clean.
        ArchitectureManager().invalidateAll()
    }

    @Test
    fun `standalone command DSL builds nested steps without running or scheduling them`() {
        val order = mutableListOf<String>()
        val cmd = commands {
            runOnce { order.add("start") }
            parallel {
                runOnce("intake") { order.add("intake") }
                runOnce("shooter") { order.add("shooter") }
            }
            defer("drive") {
                Commands.runOnce(Runnable { order.add("drive") }, "drive")
            }
        }

        assertTrue(order.isEmpty())
        assertEquals(setOf("intake", "shooter", "drive"), cmd.requirements)
        assertFalse(cmd.execute())
        assertEquals(listOf("start", "intake", "shooter", "drive"), order)
    }

    @Test
    fun `manager command DSL accepts trailing action lambdas`() {
        val manager = ArchitectureManager()
        var runs = 0
        val cmd = manager.commands {
            runOnce("intake") { runs++ }
            sequence {
                runOnce { runs++ }
            }
        }

        assertTrue(manager.scheduler().isScheduled(cmd))
        manager.executeScheduler()
        assertEquals(2, runs)
        assertFalse(manager.scheduler().isScheduled(cmd))
    }

    @Test
    fun `run trailing lambda executes every tick and retains every requirement`() {
        var runs = 0
        val cmd = commands {
            run("arm", "claw") { runs++ }
        }

        assertEquals(setOf("arm", "claw"), cmd.requirements)
        assertTrue(cmd.execute())
        assertTrue(cmd.execute())
        assertEquals(2, runs)
        cmd.invalidate()
    }

    @Test
    fun `lifecycle trailing lambdas keep start loop and end semantics`() {
        val events = mutableListOf<String>()
        val held = commands {
            startEnd("arm", start = { events.add("start") }) {
                events.add("end")
            }
        }
        assertEquals(setOf("arm"), held.requirements)
        assertTrue(held.execute())
        assertTrue(held.execute())
        held.invalidate()
        assertEquals(listOf("start", "end"), events)

        events.clear()
        val moving = commands {
            runEnd("arm", run = { events.add("loop") }) {
                events.add("end")
            }
        }
        assertEquals(setOf("arm"), moving.requirements)
        assertTrue(moving.execute())
        assertTrue(moving.execute())
        moving.invalidate()
        assertEquals(listOf("loop", "loop", "end"), events)

        events.clear()
        val started = commands {
            startRun("arm", start = { events.add("start") }) {
                events.add("loop")
            }
        }
        assertEquals(setOf("arm"), started.requirements)
        assertTrue(started.execute())
        assertTrue(started.execute())
        started.invalidate()
        assertEquals(listOf("start", "loop", "loop"), events)
    }

    @Test
    fun `trailing lambda overloads preserve action first calls`() {
        val events = mutableListOf<String>()
        val cmd = commands {
            runOnce({ events.add("old") }, "old")
            runOnce("new") { events.add("new") }
            defer({ Commands.runOnce(Runnable { events.add("deferred") }, "old") }, "old")
        }

        assertEquals(setOf("old", "new"), cmd.requirements)
        assertFalse(cmd.execute())
        assertEquals(listOf("old", "new", "deferred"), events)
    }

    @Test
    fun `empty builder builds a command that finishes immediately`() {
        val manager = ArchitectureManager()
        val cmd = CommandsBuilder().build()
        manager.schedule(cmd)
        manager.tickAll()
        assertFalse(manager.scheduler().isScheduled(cmd))
    }

    @Test
    fun `single step is returned as-is`() {
        val step = Commands.runOnce(Runnable { })
        val built = CommandsBuilder().command(step).build()
        assertSame(step, built)
    }

    @Test
    fun `a finished step advances to the next step in the same tick`() {
        val manager = ArchitectureManager()
        val order = mutableListOf<Int>()

        val cmd = CommandsBuilder()
            .runOnce(Runnable { order.add(1) })
            .runOnce(Runnable { order.add(2) })
            .build()
        manager.schedule(cmd)

        manager.tickAll()
        assertEquals(listOf(1, 2), order)
        assertFalse(manager.scheduler().isScheduled(cmd))
    }

    @Test
    fun `steps run in order across ticks`() {
        val manager = ArchitectureManager()
        val order = mutableListOf<Int>()

        // The middle step never finishes, so the last step must wait
        // behind it no matter how many ticks pass.
        val cmd = CommandsBuilder()
            .runOnce(Runnable { order.add(1) })
            .run(Runnable { })
            .runOnce(Runnable { order.add(2) })
            .build()
        manager.schedule(cmd)

        manager.tickAll()
        assertEquals(listOf(1), order)
        manager.tickAll()
        assertEquals(listOf(1), order)
        assertTrue(manager.scheduler().isScheduled(cmd))
        manager.cancel(cmd)
    }

    @Test
    fun `waitUntil holds the sequence until the condition is true`() {
        val manager = ArchitectureManager()
        var flag = false
        val order = mutableListOf<Int>()

        val cmd = CommandsBuilder()
            .runOnce(Runnable { order.add(1) })
            .waitUntil(BooleanSupplier { flag })
            .runOnce(Runnable { order.add(2) })
            .build()
        manager.schedule(cmd)

        manager.tickAll()
        manager.tickAll()
        assertEquals(listOf(1), order)

        flag = true
        manager.tickAll()
        manager.tickAll()
        assertEquals(listOf(1, 2), order)
    }

    @Test
    fun `waitMs step keeps the sequence running instead of finishing`() {
        val manager = ArchitectureManager()
        val cmd = CommandsBuilder()
            .runOnce(Runnable { })
            .waitMs(60_000)
            .runOnce(Runnable { })
            .build()
        manager.schedule(cmd)
        manager.tickAll()
        assertTrue(manager.scheduler().isScheduled(cmd))
        manager.cancel(cmd)
    }

    @Test
    fun `nested parallel runs its steps on the same tick`() {
        val manager = ArchitectureManager()
        val ran = mutableListOf<Int>()

        val cmd = CommandsBuilder()
            .parallel {
                runOnce(Runnable { ran.add(1) })
                runOnce(Runnable { ran.add(2) })
            }
            .build()
        manager.schedule(cmd)
        manager.tickAll()
        assertEquals(listOf(1, 2), ran)
    }

    @Test
    fun `nested sequence runs its steps in order inside the outer sequence`() {
        val manager = ArchitectureManager()
        val order = mutableListOf<Int>()

        val cmd = CommandsBuilder()
            .sequence {
                runOnce(Runnable { order.add(1) })
                runOnce(Runnable { order.add(2) })
            }
            .runOnce(Runnable { order.add(3) })
            .build()
        manager.schedule(cmd)

        manager.tickAll()
        manager.tickAll()
        manager.tickAll()
        assertEquals(listOf(1, 2, 3), order)
    }

    @Test
    fun `deadline ends the other steps when it finishes`() {
        val manager = ArchitectureManager()
        var otherStarted = false
        var otherEnded = false

        val cmd = CommandsBuilder()
            .deadline(Commands.runOnce(Runnable { })) {
                startEnd(Runnable { otherStarted = true }, Runnable { otherEnded = true })
            }
            .build()
        manager.schedule(cmd)
        manager.tickAll()
        manager.tickAll()
        assertTrue(otherStarted)
        assertTrue(otherEnded)
        assertFalse(manager.scheduler().isScheduled(cmd))
    }

    @Test
    fun `priority and interrupt behavior are applied to the built command`() {
        val cmd = CommandsBuilder()
            .runOnce(Runnable { })
            .priority(3)
            .interruptBehavior(InterruptionBehavior.CANCEL_INCOMING)
            .build()
        assertEquals(3, cmd.priority)
        assertEquals(InterruptionBehavior.CANCEL_INCOMING, cmd.interruptionBehavior)
    }

    @Test
    fun `manager commands builds and schedules`() {
        val manager = ArchitectureManager()
        var runs = 0

        val cmd = manager.commands {
            runOnce(Runnable { runs++ })
        }
        assertTrue(manager.scheduler().isScheduled(cmd))
        manager.tickAll()
        assertEquals(1, runs)
        assertFalse(manager.scheduler().isScheduled(cmd))
    }

    @Test
    fun `manager commands is rejected while the OpMode is inactive`() {
        val previous = Scheduler.instance
        try {
            Scheduler.setInstance(
                SchedulerImpl(Clock.instance, BooleanSupplier { false }, Blackboard())
            )
            val manager = ArchitectureManager()
            val cmd = manager.commands {
                runOnce(Runnable { })
            }
            assertFalse(manager.scheduler().isScheduled(cmd))
        } finally {
            ArchitectureManager().invalidateAll()
            Scheduler.setInstance(previous)
        }
    }
}
