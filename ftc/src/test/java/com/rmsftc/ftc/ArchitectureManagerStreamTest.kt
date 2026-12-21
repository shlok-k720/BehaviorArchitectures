@file:Suppress("DEPRECATION")

package com.rmsftc.ftc

// ArchitectureManager is deprecated for OpMode code (use
// ArchitecturalOpMode delegates); these tests exercise it directly.

import com.rmsftc.actors.core.Actors
import com.rmsftc.bttree.NodeStatus
import com.rmsftc.cmd1.cmd.Commands
import com.rmsftc.cmd2.behavior.CommandLifecycle
import com.rmsftc.cmd2.behavior.InterruptionBehavior
import com.rmsftc.cmd2.behavior.ScheduleResult
import com.rmsftc.cmd2.frp.Stream
import com.rmsftc.cmd2.frp.Streams
import com.rmsftc.cmd2.requirements.Token
import com.rmsftc.cmd2.scheduler.Scheduler
import com.rmsftc.dataflow.Dataflow
import com.rmsftc.dataflow.Nodes
import com.rmsftc.fsm.Case
import com.rmsftc.fsm.State
import com.rmsftc.goap.agent.GoapAgent
import com.rmsftc.goap.agent.GoapAgentImpl
import com.rmsftc.goap.core.WorldState
import com.rmsftc.utils.logger.Logger
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.function.Supplier

/**
 * Manager wiring for streams, actors, dataflow, and GOAP agents:
 * tickAll drives each shared runtime exactly once, scheduleStream
 * reports its result, and invalidate/reset leave nothing behind.
 * The shared runtimes are process-global, so every test cleans up.
 */
class ArchitectureManagerStreamTest {

    @AfterEach
    fun tearDown() {
        ArchitectureManager().invalidateAll()
    }

    private fun countingAgent(counter: IntArray): GoapAgent =
        GoapAgentImpl(
            Supplier {
                counter[0]++
                WorldState.empty()
            },
            WorldState.empty(),
            emptyList()
        )

    @Test
    fun `scheduleStream returns scheduled and stream runs on tickAll`() {
        val manager = ArchitectureManager()
        var runs = 0
        val stream = Streams.run(Runnable { runs++ })

        assertEquals(ScheduleResult.SCHEDULED, manager.scheduleStream(stream))
        manager.tickAll()
        assertEquals(1, runs)
        manager.tickAll()
        assertEquals(2, runs)
    }

    @Test
    fun `scheduleStream same stream twice reports already running`() {
        val manager = ArchitectureManager()
        val stream = Streams.run(Runnable { })
        assertEquals(ScheduleResult.SCHEDULED, manager.scheduleStream(stream))
        assertEquals(ScheduleResult.ALREADY_RUNNING, manager.scheduleStream(stream))
    }

    @Test
    fun `scheduleStream rejected by cancel-incoming holder`() {
        val manager = ArchitectureManager()
        val token = Token.of("shooter")
        val holder = Streams.run(Runnable { }, token)
            .withInterruptionBehavior(
                InterruptionBehavior.CANCEL_INCOMING
            )
        @Suppress("UNCHECKED_CAST")
        val holderStream = holder as Stream<Boolean>
        assertEquals(ScheduleResult.SCHEDULED, manager.scheduleStream(holderStream))
        val incoming = Streams.run(Runnable { }, token)
        assertEquals(ScheduleResult.REJECTED, manager.scheduleStream(incoming))
    }

    @Test
    fun `cancelStream stops the stream and is a no-op when unscheduled`() {
        val manager = ArchitectureManager()
        var runs = 0
        val stream = Streams.run(Runnable { runs++ })
        manager.cancelStream(stream) // never scheduled: no-op, no throw
        manager.scheduleStream(stream)
        manager.tickAll()
        assertEquals(1, runs)
        manager.cancelStream(stream)
        manager.tickAll()
        assertEquals(1, runs, "cancelled stream must not tick again")
        manager.cancelStream(stream) // already gone: still a no-op
    }

    @Test
    fun `tickAll ticks actors dataflow and agents exactly once`() {
        val manager = ArchitectureManager()
        var actorMessages = 0
        val ref = Actors.spawn<String>("counter") { behavior ->
            behavior.on(String::class.java) { _, _ -> actorMessages++ }
        }
        ref.tell("go")

        var raw = 1.0
        val seen = mutableListOf<Double>()
        Nodes.doubleSource { raw }.subscribeDouble { seen.add(it) }

        val senses = intArrayOf(0)
        manager.agent(countingAgent(senses))

        manager.tickAll()
        assertEquals(1, actorMessages)
        assertEquals(listOf(1.0), seen)
        val sensesAfterOneTick = senses[0]
        assertTrue(sensesAfterOneTick >= 1)

        raw = 2.0
        manager.tickAll()
        assertEquals(listOf(1.0, 2.0), seen)
        assertTrue(senses[0] > sensesAfterOneTick, "agent ticked again")
    }

    @Test
    fun `agent registration duplicate removal and absent removal`() {
        val manager = ArchitectureManager()
        val senses = intArrayOf(0)
        val agent = countingAgent(senses)

        assertSame(agent, manager.agent(agent))
        manager.agent(agent) // duplicate registration is a no-op
        assertEquals(listOf(agent), manager.agents())

        manager.tickAll()
        val afterOneTick = senses[0]

        assertTrue(manager.removeAgent(agent))
        assertTrue(manager.agents().isEmpty())
        assertFalse(manager.removeAgent(agent), "already removed")

        manager.tickAll()
        assertEquals(afterOneTick, senses[0], "removed agent must not tick")
    }

    @Test
    fun `invalidateAll clears agents streams actors and dataflow`() {
        val manager = ArchitectureManager()
        var streamRuns = 0
        val stream = Streams.run(Runnable { streamRuns++ })
        manager.scheduleStream(stream)
        manager.agent(countingAgent(intArrayOf(0)))

        var actorMessages = 0
        val ref = Actors.spawn<String>("counter") { behavior ->
            behavior.on(String::class.java) { _, _ -> actorMessages++ }
        }
        val seen = mutableListOf<Double>()
        Nodes.doubleSource { 1.0 }.named("raw").subscribeDouble { seen.add(it) }

        manager.tickAll()
        assertEquals(1, streamRuns)
        assertEquals(1, seen.size)
        assertTrue(Dataflow.dump().containsKey("raw"))

        manager.invalidateAll()
        assertTrue(manager.agents().isEmpty())
        assertTrue(Dataflow.dump().isEmpty(), "named nodes cleared")
        assertTrue(Actors.registered().isEmpty(), "actors cleared")

        ref.tell("late")
        manager.tickAll()
        assertEquals(1, streamRuns, "stream scheduler was reset")
        assertEquals(1, seen.size, "dataflow subscription cleared")
        assertEquals(0, actorMessages, "actor registry cleared")
        val lifecycle = Scheduler.getInstance().getLifecycle(stream)
        assertTrue(
            lifecycle == CommandLifecycle.FINISHED ||
                lifecycle == CommandLifecycle.UNKNOWN,
            "stream forgotten or finished after reset, was $lifecycle"
        )
    }

    @Test
    fun `resetAndInitialize clears agents trees and machines`() {
        val manager = ArchitectureManager()
        manager.tree { action("ok", tick = { NodeStatus.SUCCESS }) }
        manager.stateMachine { case("check") { onExecute { } } }
        manager.agent(countingAgent(intArrayOf(0)))
        assertEquals(1, manager.agents().size)

        manager.resetAndInitialize()
        assertTrue(manager.trees().isEmpty())
        assertTrue(manager.machines().isEmpty())
        assertTrue(manager.agents().isEmpty())
    }

    @Test
    fun `resetAll drops agents and clears dataflow but keeps trees`() {
        val manager = ArchitectureManager()
        manager.tree { action("ok", tick = { NodeStatus.SUCCESS }) }
        manager.agent(countingAgent(intArrayOf(0)))
        Nodes.doubleSource { 1.0 }.named("raw")

        manager.resetAll()
        assertEquals(1, manager.trees().size)
        assertTrue(manager.agents().isEmpty())
        assertTrue(Dataflow.dump().isEmpty())
    }

    @Test
    fun `invalidateAll runs every cleanup step even when one throws`() {
        val manager = ArchitectureManager()
        // A machine whose case throws on exit (stop), plus dataflow and
        // agent state that must still be cleaned up afterward.
        val throwing = object : Case(State.of("boom")) {
            override fun onExecute() {}

            override fun onTransition(other: Case?) {
                throw IllegalStateException("exit boom")
            }
        }
        manager.stateMachine { add(throwing) }
        manager.agent(countingAgent(intArrayOf(0)))
        Nodes.doubleSource { 1.0 }.named("raw")
        manager.startAll()

        val thrown = assertThrows(
            IllegalStateException::class.java
        ) { manager.invalidateAll() }
        assertEquals("exit boom", thrown.message)
        assertTrue(manager.agents().isEmpty(), "later cleanup steps still ran")
        assertTrue(Dataflow.dump().isEmpty(), "dataflow reset still ran")
    }

    @Test
    fun `cancel and cancelAllCommands stop cmd1 commands`() {
        val manager = ArchitectureManager()
        var runs = 0
        val command = Commands.run(Runnable { runs++ })
        manager.schedule(command)
        manager.tickAll()
        assertEquals(1, runs)
        manager.cancel(command)
        manager.tickAll()
        assertEquals(1, runs)

        val second = Commands.run(Runnable { runs++ })
        manager.schedule(second)
        manager.cancelAllCommands()
        manager.tickAll()
        assertEquals(1, runs)
    }

    @Test
    fun `tickTrees updateMachines executeScheduler are usable alone`() {
        val manager = ArchitectureManager()
        var treeTicks = 0
        manager.tree {
            action("count", tick = {
                treeTicks++
                NodeStatus.SUCCESS
            })
        }
        assertEquals(listOf(NodeStatus.SUCCESS), manager.tickTrees())
        assertEquals(1, treeTicks)

        var commandRuns = 0
        manager.schedule(Commands.runOnce(Runnable { commandRuns++ }))
        manager.executeScheduler()
        assertEquals(1, commandRuns)

        manager.updateMachines() // no machines: no-op
    }

    @Test
    fun `wireLogging enables module types in the logger`() {
        val manager = ArchitectureManager()
        val telemetry = RecordingTelemetry()
        val logger = manager.telemetryLogger(telemetry)
        try {
            manager.wireLogging()
            val before = telemetry.addDataCalls
            Logger.info(com.rmsftc.dataflow.logging.LogType.DATAFLOW, "dataflow", "hello")
            Logger.info(com.rmsftc.cmd2.logging.LogType.CMD2, "cmd2", "hello")
            Logger.info(com.rmsftc.actors.logging.LogType.ACTORS, "actors", "hello")
            Logger.info(com.rmsftc.goap.logging.LogType.GOAP, "goap", "hello")
            assertTrue(
                telemetry.addDataCalls >= before + 4,
                "all four module logs reached telemetry, calls=${telemetry.addDataCalls}"
            )
        } finally {
            Logger.removeLogger(logger)
        }
    }
}
