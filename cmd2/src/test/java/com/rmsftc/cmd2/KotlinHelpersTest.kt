package com.rmsftc.cmd2

import com.rmsftc.cmd2.dsl.autoScript
import com.rmsftc.cmd2.dsl.parallelBlock
import com.rmsftc.cmd2.dsl.plusAssign
import com.rmsftc.cmd2.frp.idleStream
import com.rmsftc.cmd2.frp.runEndStream
import com.rmsftc.cmd2.frp.runOnceStream
import com.rmsftc.cmd2.frp.runStream
import com.rmsftc.cmd2.frp.startEndStream
import com.rmsftc.cmd2.requirements.Token
import com.rmsftc.cmd2.scheduler.Scheduler
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

class KotlinHelpersTest {
    private val scheduler: Scheduler get() = Scheduler.getInstance()

    @BeforeEach
    fun setUp() {
        scheduler.reset()
    }

    private fun ticks(n: Int) {
        repeat(n) { scheduler.execute() }
    }

    @Test
    fun runStreamTrailingLambdaWithRequirements() {
        val arm = Token.of("arm")
        var count = 0
        // The vararg-first helper lets requirements and a trailing
        // lambda coexist, unlike Streams.run(Runnable, Token...).
        val stream = runStream(arm) { count++ }
        assertTrue(stream.requirements.contains(arm))
        scheduler.schedule(stream)
        ticks(3)
        assertEquals(3, count)
        scheduler.cancel(stream)
    }

    @Test
    fun runOnceStreamTrailingLambda() {
        var count = 0
        val stream = runOnceStream { count++ }
        scheduler.schedule(stream)
        ticks(2)
        assertEquals(1, count)
    }

    @Test
    fun runEndAndStartEndStreams() {
        var actions = 0
        var ends = 0
        val runEnd = runEndStream(Token.of("arm"), action = { actions++ }) { ends++ }
        scheduler.schedule(runEnd)
        ticks(2)
        scheduler.cancel(runEnd)
        assertEquals(2, actions)
        assertEquals(1, ends)

        var starts = 0
        val startEnd = startEndStream(start = { starts++ }) { ends++ }
        scheduler.schedule(startEnd)
        ticks(2)
        scheduler.cancel(startEnd)
        assertEquals(1, starts)
        assertEquals(2, ends)
    }

    @Test
    fun idleStreamClaimsRequirements() {
        val arm = Token.of("arm")
        val idle = idleStream(arm)
        assertTrue(idle.requirements.contains(arm))
        scheduler.schedule(idle)
        ticks(2)
        assertTrue(idle.isScheduled)
        scheduler.cancel(idle)
    }

    @Test
    fun autoScriptReceiverLambdaAndPlusAssign() {
        var count = 0
        val script = autoScript {
            runOnce { count++ }
            this += runOnceStream { count++ }
            // parallelBlock, not parallel { }: the Java Consumer form
            // would add these steps to the outer script instead.
            parallelBlock {
                runOnce { count++ }
            }
        }
        scheduler.schedule(script)
        ticks(6)
        assertEquals(3, count)
    }
}
