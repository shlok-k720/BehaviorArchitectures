@file:Suppress("DEPRECATION")

package com.rmsftc.ftc

// ArchitectureManager is deprecated for OpMode code (use
// ArchitecturalOpMode delegates); these tests exercise it directly.

import com.rmsftc.actors.core.Actors
import com.rmsftc.bttree.NodeStatus
import com.rmsftc.cmd2.behavior.InterruptionBehavior
import com.rmsftc.cmd2.frp.Stream
import com.rmsftc.cmd2.frp.Streams
import com.rmsftc.cmd2.behavior.CommandLifecycle
import com.rmsftc.cmd2.requirements.Token
import com.rmsftc.cmd2.scheduler.Scheduler
import com.rmsftc.dataflow.DataflowRuntimeImpl
import com.rmsftc.dataflow.Nodes
import com.rmsftc.goap.agent.GoapAgent
import com.rmsftc.goap.agent.GoapAgentImpl
import com.rmsftc.goap.core.WorldState
import com.rmsftc.utils.blackboard.Blackboard
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.function.Consumer
import java.util.function.Supplier

/**
 * Converter paths the plain converter tests do not cover: TreeCommand
 * reuse, and the stream factories (actors / dataflow / GOAP) including
 * streamAction's handling of a rejected stream.
 */
class ArchitectureConverterStreamTest {

    @AfterEach
    fun tearDown() {
        ArchitectureManager().invalidateAll()
    }

    @Test
    fun `tree command can run twice`() {
        val board = Blackboard()
        var ticks = 0
        val tree = Trees.KotlinBuilder.rootTree(board) {
            action("ok", tick = {
                ticks++
                NodeStatus.SUCCESS
            })
        }
        val command = ArchitectureConverter.toCommand(tree)

        assertFalse(command.execute(), "first run finishes")
        assertEquals(1, ticks)
        assertFalse(command.execute(), "second run also finishes, not stuck finished")
        assertEquals(2, ticks, "tree ticked again on the second run")
    }

    @Test
    fun `tree command running then success then reuse`() {
        val board = Blackboard()
        var ticks = 0
        val tree = Trees.KotlinBuilder.rootTree(board) {
            action("work", tick = {
                ticks++
                if (ticks % 2 == 1) NodeStatus.RUNNING else NodeStatus.SUCCESS
            })
        }
        val command = ArchitectureConverter.toCommand(tree)

        assertTrue(command.execute())
        assertFalse(command.execute())
        // Reuse: lastRunning must reset, or isRunning() reports the old
        // SUCCESS and the command ends without ticking.
        assertTrue(command.execute())
        assertFalse(command.execute())
        assertEquals(4, ticks)
    }

    @Test
    fun `tickActors stream processes actor mailboxes`() {
        var messages = 0
        val ref = Actors.spawn<String>("counter") { behavior ->
            behavior.on(String::class.java) { _, _ -> messages++ }
        }
        ref.tell("go")
        val stream = ArchitectureConverter.tickActors()
        stream.execute()
        assertEquals(1, messages)
    }

    @Test
    fun `tell stream sends one message then finishes`() {
        var messages = 0
        val ref = Actors.spawn<String>("counter") { behavior ->
            behavior.on(String::class.java) { _, _ -> messages++ }
        }
        val manager = ArchitectureManager()
        manager.scheduleStream(ArchitectureConverter.tell(ref, "go"))
        manager.tickAll() // stream scheduler runs tell; Actors.tick delivers
        assertEquals(1, messages)
    }

    @Test
    fun `fromNode ticks its runtime and finishes when done`() {
        val runtime = DataflowRuntimeImpl()
        var raw = 1.0
        val output = Nodes.doubleSource(runtime) { raw }
        val seen = mutableListOf<Double>()
        output.subscribeDouble { seen.add(it) }
        val done = Nodes.booleanSource(runtime) { raw >= 2.0 }

        // Drive it the way an OpMode does: through the stream scheduler
        // (direct execute() calls share one stream tick and memoize).
        val manager = ArchitectureManager()
        val stream = ArchitectureConverter.fromNode(output, done)
        manager.scheduleStream(stream)
        Scheduler.getInstance().execute()
        assertEquals(listOf(1.0), seen, "fromNode ticked the node's runtime")
        assertEquals(
            CommandLifecycle.RUNNING,
            Scheduler.getInstance().getLifecycle(stream)
        )
        raw = 2.0
        Scheduler.getInstance().execute()
        assertEquals(listOf(1.0, 2.0), seen)
        assertEquals(
            CommandLifecycle.FINISHED,
            Scheduler.getInstance().getLifecycle(stream),
            "done once the condition holds"
        )
    }

    @Test
    fun `fromNode rejects nodes from different runtimes`() {
        val output = Nodes.doubleSource(DataflowRuntimeImpl()) { 1.0 }
        val done = Nodes.booleanSource(DataflowRuntimeImpl()) { true }
        assertThrows(IllegalArgumentException::class.java) {
            ArchitectureConverter.fromNode(output, done)
        }
    }

    @Test
    fun `runNode writes output to sink every tick`() {
        val runtime = DataflowRuntimeImpl()
        var raw = 1.0
        val output = Nodes.doubleSource(runtime) { raw }
        val seen = mutableListOf<Double>()
        val manager = ArchitectureManager()
        val stream = ArchitectureConverter.runNode(output, Consumer { seen.add(it) })
        manager.scheduleStream(stream)
        Scheduler.getInstance().execute()
        raw = 2.0
        Scheduler.getInstance().execute()
        assertEquals(listOf(1.0, 2.0), seen)
        assertEquals(
            CommandLifecycle.RUNNING,
            Scheduler.getInstance().getLifecycle(stream),
            "runNode never finishes on its own"
        )
    }

    @Test
    fun `runNode on shared runtime is driven by the stream alone`() {
        var raw = 1.0
        val output = Nodes.doubleSource { raw }
        val seen = mutableListOf<Double>()
        // Stream-scheduler-only driving: no tickAll, so the stream is
        // the one ticking the shared dataflow runtime.
        val manager = ArchitectureManager()
        val stream = ArchitectureConverter.runNode(output, Consumer { seen.add(it) })
        manager.scheduleStream(stream)
        Scheduler.getInstance().execute()
        raw = 3.0
        Scheduler.getInstance().execute()
        assertEquals(listOf(1.0, 3.0), seen)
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
    fun `tickAgent stream ticks the agent`() {
        val senses = intArrayOf(0)
        val manager = ArchitectureManager()
        val stream = ArchitectureConverter.tickAgent(countingAgent(senses))
        manager.scheduleStream(stream)
        Scheduler.getInstance().execute()
        assertTrue(senses[0] >= 1)
        val after = senses[0]
        Scheduler.getInstance().execute()
        assertTrue(senses[0] > after)
    }

    @Test
    fun `runAgent finishes when goal already reached`() {
        val senses = intArrayOf(0)
        val stream = ArchitectureConverter.runAgent(countingAgent(senses))
        // Empty goal is already satisfied, so the until-condition ends it.
        assertTrue(stream.execute())
    }

    @Test
    fun `streamAction runs stream to completion`() {
        val manager = ArchitectureManager()
        var runs = 0
        val action = ArchitectureConverter.streamAction(
            "work",
            Supplier { Streams.runOnce(Runnable { runs++ }) }
        ).build()

        assertTrue(action.isDone(), "not started yet: nothing running")
        action.perform()
        assertFalse(action.isDone(), "stream scheduled, not finished")
        manager.tickAll()
        assertEquals(1, runs)
        assertTrue(action.isDone(), "stream finished, action done")
        action.end(true)
    }

    @Test
    fun `streamAction rejected stream reports done instead of hanging`() {
        val manager = ArchitectureManager()
        val token = Token.of("shooter")
        val holder = Streams.run(Runnable { }, token)
            .withInterruptionBehavior(InterruptionBehavior.CANCEL_INCOMING)
        @Suppress("UNCHECKED_CAST")
        manager.scheduleStream(holder as Stream<Boolean>)

        var runs = 0
        val action = ArchitectureConverter.streamAction(
            "blocked",
            Supplier { Streams.run(Runnable { runs++ }, token) }
        ).build()
        action.perform()
        assertTrue(
            action.isDone(),
            "rejected stream: action done so the agent replans, not stuck"
        )
        manager.tickAll()
        assertEquals(0, runs, "rejected stream never ran")
        action.end(false)
    }

    @Test
    fun `streamAction end early cancels the stream`() {
        val manager = ArchitectureManager()
        var runs = 0
        val action = ArchitectureConverter.streamAction(
            "long",
            Supplier { Streams.run(Runnable { runs++ }) }
        ).build()
        action.perform()
        manager.tickAll()
        assertEquals(1, runs)
        action.end(false) // aborted
        manager.tickAll()
        assertEquals(1, runs, "stream cancelled when the action ended early")
    }
}
