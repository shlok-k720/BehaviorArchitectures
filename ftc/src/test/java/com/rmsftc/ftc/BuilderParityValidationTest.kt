package com.rmsftc.ftc

import com.rmsftc.bttree.NodeStatus
import com.rmsftc.cmd1.BlockedBehavior
import com.rmsftc.cmd1.ConflictBehavior
import com.rmsftc.cmd1.cmd.Commands
import com.rmsftc.fsm.State
import com.rmsftc.utils.logger.Logger
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.function.BooleanSupplier
import java.util.function.Supplier

private enum class Phase { INTAKE, SHOOT }

class BuilderParityValidationTest {

    @AfterEach
    fun tearDown() {
        ArchitectureManager().invalidateAll()
    }

    @Test
    fun `kotlin fsm builder step vocabulary`() {
        val events = mutableListOf<String>()
        val machine = stateMachine {
            instant("a") { events.add("a") }
            waitMs("b", 0)
            waitUntil(Phase.INTAKE, BooleanSupplier { true })
            print("c", "hello")
            case("e") { onExecute { transitionToNext() } }
        }
        machine.start()
        repeat(10) { if (!machine.isFinished()) machine.update() }
        assertTrue(machine.isFinished())
        assertEquals(listOf("a"), events)

        // startEnd runs until the machine leaves it (here: stop()).
        val held = stateMachine {
            startEnd("d", Runnable { events.add("d-start") }, Runnable { events.add("d-end") })
        }
        held.start()
        held.update()
        assertEquals(listOf("a", "d-start"), events)
        held.stop()
        assertEquals(listOf("a", "d-start", "d-end"), events)
    }

    @Test
    fun `commands builder new steps`() {
        var runs = 0
        val cmd = CommandsBuilder()
            .none()
            .either(Commands.runOnce(Runnable { runs++ }), Commands.none(),
                BooleanSupplier { true })
            .defer(Supplier { Commands.runOnce(Runnable { runs++ }) })
            .await(Commands.none())
            .build()
        repeat(10) { if (cmd.execute()) return@repeat }
        assertEquals(2, runs)
    }

    @Test
    fun `commands builder settings applied by build`() {
        val cmd = CommandsBuilder()
            .runOnce(Runnable { })
            .name("auto")
            .blockedBehavior(BlockedBehavior.QUEUE)
            .conflictBehavior(ConflictBehavior.QUEUE)
            .runsWhenDisabled(true)
            .build()
        assertEquals("auto", cmd.name)
        assertEquals(BlockedBehavior.QUEUE, cmd.blockedBehavior)
        assertEquals(ConflictBehavior.QUEUE, cmd.conflictBehavior)
        assertEquals(true, cmd.runsWhenDisabled)
    }

    @Test
    fun `blank names fail eagerly with the step named`() {
        val manager = ArchitectureManager()
        val e1 = assertThrows(IllegalArgumentException::class.java) {
            manager.tree { action("  ", tick = { NodeStatus.SUCCESS }) }
        }
        assertTrue(e1.message!!.contains("action"), e1.message)
        val e2 = assertThrows(IllegalArgumentException::class.java) {
            manager.stateMachine { case(" ") { onExecute { } } }
        }
        assertTrue(e2.message!!.contains("case"), e2.message)
        val e3 = assertThrows(IllegalArgumentException::class.java) {
            CommandsBuilder().name("")
        }
        assertTrue(e3.message!!.contains("CommandsBuilder"), e3.message)
        val e4 = assertThrows(IllegalArgumentException::class.java) {
            LogCatCommand(" ")
        }
        assertTrue(e4.message!!.contains("LogCatCommand"), e4.message)
        val e5 = assertThrows(IllegalArgumentException::class.java) {
            ArchitectureConverter.toCommand(
                manager.stateMachine { case("x") { onExecute { transitionToNext() } } },
                " "
            )
        }
        assertTrue(e5.message!!.contains("StateMachineCommand"), e5.message)
    }

    @Test
    fun `negative waits and bad counts fail eagerly`() {
        assertThrows(IllegalArgumentException::class.java) {
            CommandsBuilder().waitMs(-1)
        }
        val e = assertThrows(IllegalArgumentException::class.java) {
            stateMachine { waitMs("wait", -5) }
        }
        assertTrue(e.message!!.contains("wait"), e.message)
        assertThrows(IllegalArgumentException::class.java) {
            ArchitectureManager().tree {
                retry("again", 0) { action("x", tick = { NodeStatus.SUCCESS }) }
            }
        }
        assertThrows(IllegalArgumentException::class.java) {
            ArchitectureManager().tree {
                waitMs("slow", -1) { action("x", tick = { NodeStatus.SUCCESS }) }
            }
        }
    }

    @Test
    fun `null requirement token fails with step named`() {
        @Suppress("UNCHECKED_CAST")
        val tokens = arrayOf<Any?>(null) as Array<Any>
        val e = assertThrows(IllegalArgumentException::class.java) {
            CommandsBuilder().runOnce(Runnable { }, *tokens)
        }
        assertTrue(e.message!!.contains("runOnce"), e.message)
    }

    @Test
    fun `telemetryLogger second call replaces instead of doubling`() {
        val manager = ArchitectureManager()
        val telemetry = RecordingTelemetry()
        val first = manager.telemetryLogger(telemetry)
        val second = manager.telemetryLogger(telemetry)
        try {
            val before = telemetry.addDataCalls
            Logger.log("test", "hello")
            assertEquals(before + 1, telemetry.addDataCalls)
        } finally {
            Logger.removeLogger(first)
            Logger.removeLogger(second)
        }
    }

    @Test
    fun `telemetryLogger replaces across managers`() {
        val telemetry = RecordingTelemetry()
        val first = ArchitectureManager().telemetryLogger(telemetry)
        val second = ArchitectureManager().enableLogging(telemetry)
        try {
            val before = telemetry.addDataCalls
            Logger.log("test", "hello")
            assertEquals(before + 1, telemetry.addDataCalls)
        } finally {
            Logger.removeLogger(first)
            Logger.removeLogger(second)
            // enableLogging wired module sinks; unwire so other tests
            // do not log into a detached telemetry.
            com.rmsftc.cmd2.logging.Log.setSink(null)
            com.rmsftc.actors.logging.Log.setSink(null)
            com.rmsftc.dataflow.logging.Log.setSink(null)
            com.rmsftc.goap.logging.Log.setSink(null)
        }
    }

    @Test
    fun `kotlin manager entry points unchanged`() {
        val manager = ArchitectureManager()
        var ticks = 0
        manager.tree {
            action("count", tick = {
                ticks++
                NodeStatus.SUCCESS
            })
        }
        manager.stateMachine {
            case("only") { onExecute { transitionToNext() } }
        }
        manager.commands {
            runOnce(Runnable { ticks++ })
            sequence {
                runOnce(Runnable { ticks++ })
            }
        }
        manager.startAll()
        repeat(5) { manager.tickAll() }
        assertTrue(ticks >= 3, "ticks=$ticks")
    }

    @Test
    fun `state based fsm steps`() {
        var runs = 0
        val machine = stateMachine {
            run(State.of("spin"), Runnable { runs++ })
            initial(State.of("spin"))
        }
        machine.start()
        machine.update()
        assertEquals(1, runs)
        machine.stop()
    }
}
