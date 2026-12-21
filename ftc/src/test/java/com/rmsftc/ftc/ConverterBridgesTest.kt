@file:Suppress("DEPRECATION")

package com.rmsftc.ftc

// ArchitectureManager is deprecated for OpMode code (use
// ArchitecturalOpMode delegates); these tests exercise it directly.

import com.rmsftc.cmd1.EndCondition
import com.rmsftc.cmd1.cmd.CommandImpl
import com.rmsftc.cmd1.cmd.Commands
import com.rmsftc.cmd2.frp.Streams
import com.rmsftc.cmd2.requirements.Token
import com.rmsftc.goap.agent.GoapAgent
import com.rmsftc.goap.agent.GoapAgentImpl
import com.rmsftc.goap.core.Fact
import com.rmsftc.goap.core.GoapAction
import com.rmsftc.goap.core.WorldState
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.function.Supplier

class ConverterBridgesTest {

    @AfterEach
    fun tearDown() {
        ArchitectureManager().invalidateAll()
    }

    private val hasBall: Fact<Boolean> = Fact.of(false)

    private fun agentTowardBall(sensed: () -> Boolean, onPerform: () -> Unit): GoapAgent {
        val grab = GoapAction.named("grab")
            .effect(hasBall, true)
            .perform(Runnable { onPerform() })
            .doneWhen { sensed() }
            .build()
        return GoapAgentImpl(
            Supplier { WorldState.empty().with(hasBall, sensed()) },
            WorldState.empty().with(hasBall, true),
            listOf(grab)
        )
    }

    @Test
    fun `goap agent as command finishes when goal reached`() {
        var ball = false
        var performs = 0
        val agent = agentTowardBall({ ball }) {
            performs++
            ball = true
        }
        val command = ArchitectureConverter.toCommand(agent)
        // First tick: plans, performs (ball grabbed), goal reached.
        assertFalse(command.execute(), "finished once the goal holds")
        assertEquals(1, performs)
    }

    @Test
    fun `goap agent as command stays running until goal and interrupt stops ticking`() {
        var performs = 0
        val agent = agentTowardBall({ false }) { performs++ }
        val command = ArchitectureConverter.toCommand(agent, "grabBall")
        assertEquals("grabBall", command.name)
        assertTrue(command.execute(), "goal not reached: still running")
        assertEquals(1, performs)
        command.invalidate()
        // No more ticks reach the agent after interrupt.
        assertEquals(1, performs)
    }

    @Test
    fun `cmd2 stream as cmd1 command flips execute polarity`() {
        var runs = 0
        val wrapped = ArchitectureConverter.toCommand(
            Streams.runOnce(Runnable { runs++ })
        )
        assertFalse(wrapped.execute(), "cmd1 execute: false means finished")
        assertEquals(1, runs)
    }

    @Test
    fun `cmd2 stream as cmd1 command carries requirements and interrupt`() {
        val token = Token.of("shooter")
        var runs = 0
        val stream = Streams.run(Runnable { runs++ }, token)
        val wrapped = ArchitectureConverter.toCommand(stream)
        assertTrue(wrapped.requirements.contains(token))
        assertTrue(wrapped.execute())
        assertEquals(1, runs)
        wrapped.invalidate()
        // Interrupted stream does not run again through the wrapper.
        assertEquals(1, runs)
    }

    @Test
    fun `cmd1 command as stream finishes when command finishes`() {
        var runs = 0
        val stream = ArchitectureConverter.toStream(
            Commands.runOnce(Runnable { runs++ })
        )
        assertTrue(stream.execute(), "cmd2 execute: true means finished")
        assertEquals(1, runs)
    }

    @Test
    fun `cmd1 command as stream interrupt invalidates the command`() {
        var ends = 0
        val command = object : CommandImpl() {
            override fun start() {}
            override fun loop() {}
            override fun isRunning(): Boolean = true
            override fun end(endCondition: EndCondition) {
                if (endCondition == EndCondition.INTERRUPTED) ends++
            }
        }
        val manager = ArchitectureManager()
        val stream = ArchitectureConverter.toStream(command, Token.of("arm"))
        assertTrue(stream.requirements.any { it.name == "arm" })
        manager.scheduleStream(stream)
        manager.tickAll()
        manager.cancelStream(stream)
        assertEquals(1, ends)
    }

    @Test
    fun `commandAction runs cmd1 command to completion`() {
        var runs = 0
        val action = ArchitectureConverter.commandAction(
            "work",
            Supplier { Commands.runOnce(Runnable { runs++ }) }
        ).build()
        assertTrue(action.isDone(), "not started yet")
        action.perform()
        // Inline: the first done check ticks the command, and a runOnce
        // finishes in that tick, so the action is already done.
        assertTrue(action.isDone(), "first done check ticks and finishes it")
        assertEquals(1, runs)
        action.end(true)
    }

    @Test
    fun `commandAction end early interrupts the command`() {
        var ends = 0
        val never = object : CommandImpl() {
            override fun start() {}
            override fun loop() {}
            override fun isRunning(): Boolean = true
            override fun end(endCondition: EndCondition) {
                if (endCondition == EndCondition.INTERRUPTED) ends++
            }
        }
        val action = ArchitectureConverter.commandAction(
            "long", Supplier { never }
        ).build()
        action.perform()
        assertFalse(action.isDone())
        action.end(false)
        assertEquals(1, ends)
    }
}
