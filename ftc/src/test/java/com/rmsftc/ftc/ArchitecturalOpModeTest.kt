@file:Suppress("DEPRECATION")

package com.rmsftc.ftc

// ArchitectureManager is deprecated for OpMode code (use
// ArchitecturalOpMode delegates); these tests exercise it directly.

import com.rmsftc.bttree.NodeStatus
import com.rmsftc.cmd1.cmd.Commands
import com.rmsftc.cmd1.scheduler.Scheduler
import com.rmsftc.cmd1.scheduler.SchedulerImpl
import java.util.function.Consumer
import java.util.function.Supplier
import com.rmsftc.fsm.State
import com.rmsftc.fsm.StateMachine
import com.rmsftc.ftc.fsm.TestCase
import com.qualcomm.robotcore.eventloop.opmode.OpMode
import com.qualcomm.robotcore.robocol.TelemetryMessage
import org.firstinspires.ftc.robotcore.internal.opmode.OpModeServices
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

private class TestOpMode : ArchitecturalOpMode() {
    val events = mutableListOf<String>()
    var treeTicks = 0
    var commandRuns = 0
    var machine: StateMachine? = null
    var stuckCase: TestCase? = null
    var interruptAfterFirstLoop = false
    var loopsRemaining = 0

    override fun onInit() {
        events.add("init")
    }

    override fun build(manager: ArchitectureManager) {
        events.add("build")
        manager.tree {
            action("count", tick = {
                treeTicks++
                NodeStatus.RUNNING
            })
        }
        val stuck = TestCase(State.of("stuck"))
        stuckCase = stuck
        machine = manager.stateMachine { add(stuck) }
        manager.commands {
            runOnce(Runnable { commandRuns++ })
        }
    }

    override fun onInitLoop() {
        events.add("initLoop")
    }

    override fun onStart() {
        events.add("start")
    }

    override fun onLoop() {
        events.add("loop")
        loopsRemaining--
        if (interruptAfterFirstLoop && events.count { it == "loop" } == 1) {
            interrupt()
        }
    }

    override fun onStop() {
        events.add("stop")
    }

    /** Drives the runOpMode lifecycle without a real OpMode start: init,
     * build, [initTicks] init loops, then [ticks] loops (stopping early
     * if stop is requested). */
    fun runForTest(ticks: Int, initTicks: Int = 2) {
        onInit()
        build(manager)
        var initLeft = initTicks
        runInitLoop { initLeft-- > 0 }
        loopsRemaining = ticks
        // opModeIsActive() is a repeatable state query, so the supplier
        // must be one too: it reads state, onLoop() advances it.
        runLoop { loopsRemaining > 0 && !isStopRequested() }
    }
}

class ArchitecturalOpModeTest {

    @Test
    fun `runOpMode runs init build start loop and stop in order`() {
        val opMode = TestOpMode()
        opMode.telemetry = RecordingTelemetry()
        opMode.runForTest(3)


        assertEquals(listOf("init", "build", "initLoop", "initLoop", "start", "loop", "loop", "loop", "stop"), opMode.events)
        assertEquals(3, opMode.treeTicks)
        assertEquals(1, opMode.commandRuns)
        assertEquals(3, opMode.stuckCase!!.ticks)
        assertEquals(5, (opMode.telemetry as RecordingTelemetry).updateCalls)
        // runStop invalidated the machine before onStop: it finished and its case was exited.
        assertTrue(opMode.machine!!.isFinished())
        assertEquals(1, opMode.stuckCase!!.transitions)
    }

    @Test
    fun `interrupt aborts everything and ends the run early`() {
        val opMode = TestOpMode()
        installFakeOpModeServices(opMode)
        opMode.interruptAfterFirstLoop = true
        opMode.runForTest(100)


        assertEquals(listOf("init", "build", "initLoop", "initLoop", "start", "loop", "stop"), opMode.events)
        assertEquals(1, opMode.treeTicks)
        assertTrue(opMode.machine!!.isFinished())
    }

    @Test
    fun `delegate methods build and tick without the manager`() {
        var treeTicks = 0
        var commandRuns = 0
        val opMode = object : ArchitecturalOpMode() {
            override fun build() {
                tree(Consumer { b ->
                    b.action("count", Supplier {
                        treeTicks++
                        NodeStatus.RUNNING
                    })
                })
                commands(Consumer { b ->
                    b.runOnce(Runnable { commandRuns++ })
                })
                schedule(Commands.runOnce(Runnable { commandRuns++ }))
            }

            fun buildForTest() = build()
        }
        opMode.telemetry = RecordingTelemetry()
        opMode.buildForTest()
        assertEquals(1, opMode.trees().size)
        assertSame(Scheduler.instance, opMode.scheduler())
        // scheduler() is the interface type; cast for impl-only accessors.
        val impl = opMode.scheduler() as SchedulerImpl
        assertSame(impl.blackboard(), opMode.blackboard())
        assertTrue(impl.runningCommands().isNotEmpty())
        // The deprecated manager view shares the delegates' state.
        assertEquals(1, opMode.manager.trees().size)
        assertSame(opMode.blackboard(), opMode.manager.blackboard())
        assertSame(opMode.scheduler(), opMode.manager.scheduler())
        opMode.startAll()
        opMode.tickAll()
        assertEquals(1, treeTicks)
        assertEquals(2, commandRuns)
        opMode.invalidateAll()
    }

    @Test
    fun `base class with no overrides runs cleanly`() {
        var loops = 0
        val opMode = object : ArchitecturalOpMode() {
            override fun build(manager: ArchitectureManager) {}
            override fun onLoop() {
                loops++
            }
        }
        opMode.telemetry = RecordingTelemetry()
        opMode.runLoop { loops < 2 }
        assertEquals(2, loops)
    }
}

/** Installs a fake [OpModeServices] so `requestOpModeStop()` works without
 * a real OpMode manager: it just flips the stopRequested flag, like the
 * runtime would. The field lives on the SDK's package-private
 * OpModeInternal, hence reflection. */
private fun installFakeOpModeServices(opMode: ArchitecturalOpMode) {
    val services = object : OpModeServices {
        override fun refreshUserTelemetry(telemetry: TelemetryMessage, sInterval: Double) {}

        override fun requestOpModeStop(opMode: OpMode) {
            setOpModeField(opMode, "stopRequested", true)
        }
    }
    setOpModeField(opMode, "internalOpModeServices", services)
}

private fun setOpModeField(opMode: OpMode, name: String, value: Any) {
    var cls: Class<*>? = opMode.javaClass
    while (cls != null) {
        try {
            val field = cls.getDeclaredField(name)
            field.isAccessible = true
            field.set(opMode, value)
            return
        } catch (e: NoSuchFieldException) {
            cls = cls.superclass
        }
    }
    throw NoSuchFieldException(name)
}
