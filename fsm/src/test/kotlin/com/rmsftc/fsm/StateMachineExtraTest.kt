package com.rmsftc.fsm

import com.rmsftc.fsm.cases.InstantCase
import com.rmsftc.fsm.cases.PrintCase
import com.rmsftc.fsm.cases.RunCase
import com.rmsftc.fsm.cases.StartEndCase
import com.rmsftc.fsm.cases.WaitCase
import com.rmsftc.fsm.cases.WaitUntilCase
import com.rmsftc.utils.Clock
import com.rmsftc.utils.blackboard.Blackboard
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** State, Case, CaseBuilder, and StateMachine edges beyond the main
 * fsm tests, plus the built-in cases' target forms. */
class StateMachineExtraTest {

    // ---- State ----

    @Test
    fun `states are equal by name with matching hash codes`() {
        val a = State.of("IDLE")
        val b = State.of(TestStates.IDLE)
        assertEquals(a, b)
        assertEquals(a.hashCode(), b.hashCode())
        assertEquals("IDLE", a.toString())
        assertFalse(a == State.of("idle"))
        assertFalse(a.equals("IDLE"))
    }

    @Test
    fun `state rejects a null enum`() {
        assertThrows(IllegalArgumentException::class.java) {
            State.of(null as Enum<*>?)
        }
    }

    // ---- Case ----

    @Test
    fun `case rejects a null state`() {
        assertThrows(IllegalArgumentException::class.java) {
            object : Case(null as State?) {
                override fun onExecute() {}
            }
        }
    }

    @Test
    fun `detached case cannot transition or read machine data`() {
        val detached = TestCase(State.of("A"))
        val other = TestCase(State.of("B"))
        assertThrows(IllegalStateException::class.java) {
            detached.transition(State.of("B"))
        }
        assertThrows(IllegalStateException::class.java) {
            detached.transition(other)
        }
        assertThrows(IllegalStateException::class.java) {
            detached.transitionToNext()
        }
    }

    @Test
    fun `transition to a null case throws`() {
        val a = TestCase(State.of("A"))
        machine(a)
        assertThrows(IllegalArgumentException::class.java) {
            a.transition(null as Case?)
        }
    }

    @Test
    fun `case reports its state`() {
        val a = TestCase(State.of(TestStates.WORKING))
        assertEquals(State.of("WORKING"), a.state)
    }

    @Test
    fun `case can read the machine clock and blackboard`() {
        val clock = FakeClock()
        val board = Blackboard()
        var seenNanos = -1L
        var seenBoard: Blackboard? = null
        val probe = object : Case(State.of("A")) {
            override fun onExecute() {
                seenNanos = nowNanos()
                seenBoard = blackboard()
            }
        }
        val m = StateMachine(board, clock.clock(), probe)
        m.start()
        clock.advanceMs(5)
        m.update()
        assertEquals(5_000_000L, seenNanos)
        assertSame(board, seenBoard)
        assertSame(board, m.blackboard())
    }

    // ---- CaseBuilder ----

    @Test
    fun `case builder setters return the builder`() {
        val builder = CaseBuilder(State.of("A"))
        assertSame(builder, builder.setOnStart(Runnable {}))
        assertSame(builder, builder.setOnExecute(Runnable {}))
        assertSame(builder, builder.setOnTransition { })
    }

    @Test
    fun `case build and builder build make builders for the state`() {
        assertEquals(State.of("A"), Case.build(State.of("A")).state)
        assertEquals(State.of("B"), CaseBuilder.build(State.of("B")).state)
    }

    @Test
    fun `case builder with null actions is a no-op case`() {
        val builder = CaseBuilder(State.of("A"))
        builder.setOnStart(null)
        builder.setOnExecute(null)
        builder.setOnTransition(null)
        val (m, _) = machine(builder)
        m.start()
        m.update()
        m.stop()
        assertFalse(m.isRunning())
    }

    @Test
    fun `case builder transition action sees null on finish`() {
        var seen: Case? = TestCase(State.of("X"))
        var calls = 0
        val builder = CaseBuilder(State.of("A"))
            .setOnExecute(Runnable { })
            .setOnTransition { other ->
                calls++
                seen = other
            }
        val (m, _) = machine(builder)
        m.start()
        m.transitionToNext()
        m.update()
        assertEquals(1, calls)
        assertNull(seen)
        assertTrue(m.isFinished())
    }

    // ---- StateMachine construction ----

    @Test
    fun `machine rejects null blackboard clock and case`() {
        assertThrows(IllegalArgumentException::class.java) {
            StateMachine(null as Blackboard?, TestCase(State.of("A")))
        }
        assertThrows(IllegalArgumentException::class.java) {
            StateMachine(
                Blackboard(), null as Clock?, TestCase(State.of("A"))
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            StateMachine().addCase(null)
        }
    }

    @Test
    fun `addCase chains and appends in order`() {
        val a = TestCase(State.of("A"))
        val b = TestCase(State.of("B"))
        val m = StateMachine()
        assertSame(m, m.addCase(a))
        m.addCase(b)
        assertEquals(listOf(a, b), m.cases)
    }

    @Test
    fun `cases list cannot be modified from outside`() {
        val (m, _) = machine(TestCase(State.of("A")))
        assertThrows(UnsupportedOperationException::class.java) {
            (m.cases as MutableList<Case>).clear()
        }
    }

    @Test
    fun `case added while running can be transitioned to`() {
        val a = TestCase(State.of("A"))
        val b = TestCase(State.of("B"))
        val (m, _) = machine(a)
        m.start()
        m.addCase(b)
        m.transitionTo(State.of("B"))
        m.update()
        assertSame(b, m.currentCase)
        assertEquals(1, b.starts)
    }

    @Test
    fun `machine clock is the injected clock`() {
        val clock = FakeClock()
        val m = StateMachine(clock.clock(), TestCase(State.of("A")))
        clock.advanceMs(3)
        assertEquals(3_000_000L, m.clock.nowNanos())
    }

    @Test
    fun `empty machine start update stop and reset are harmless`() {
        val m = StateMachine()
        assertTrue(m.isFinished())
        assertFalse(m.isRunning())
        assertNull(m.currentCase)
        assertNull(m.currentState)
        m.start()
        m.update()
        m.stop()
        m.reset()
        assertTrue(m.isFinished())
        assertThrows(IllegalArgumentException::class.java) {
            m.start(State.of("A"))
        }
    }

    // ---- StateMachine running behavior ----

    @Test
    fun `start while running switches to the first case`() {
        val a = TestCase(State.of("A"))
        val b = TestCase(State.of("B"))
        val (m, _) = machine(a, b)
        m.start(State.of("B"))
        assertSame(b, m.currentCase)
        m.start()
        assertSame(a, m.currentCase)
        assertEquals(1, b.transitions)
        assertSame(a, b.lastTransitionOther)
        assertEquals(1, a.starts)
    }

    @Test
    fun `start at the current state restarts that case`() {
        val a = TestCase(State.of("A"))
        val (m, _) = machine(a)
        m.start()
        m.update()
        m.start(State.of("A"))
        assertEquals(2, a.starts)
        assertEquals(1, a.transitions)
        assertSame(a, a.lastTransitionOther)
    }

    @Test
    fun `stop when not running and double stop are no-ops`() {
        val a = TestCase(State.of("A"))
        val (m, _) = machine(a)
        m.stop()
        assertEquals(0, a.transitions)
        m.start()
        m.stop()
        m.stop()
        assertEquals(1, a.transitions)
        assertNull(a.lastTransitionOther)
    }

    @Test
    fun `update after finish does nothing`() {
        val a = TestCase(State.of("A"))
        val (m, _) = machine(a)
        m.start()
        m.transitionToNext()
        m.update()
        assertTrue(m.isFinished())
        val ticks = a.ticks
        m.update()
        assertEquals(ticks, a.ticks)
    }

    @Test
    fun `reset while running stops and the next start begins at the first case`() {
        val a = TestCase(State.of("A"))
        val b = TestCase(State.of("B"))
        val (m, _) = machine(a, b)
        m.start(State.of("B"))
        m.reset()
        assertFalse(m.isRunning())
        assertEquals(1, b.transitions)
        m.start()
        assertSame(a, m.currentCase)
    }

    @Test
    fun `transitionTo rejects null and unknown and not-running`() {
        val a = TestCase(State.of("A"))
        val (m, _) = machine(a)
        assertThrows(IllegalArgumentException::class.java) {
            m.transitionTo(null)
        }
        assertThrows(IllegalArgumentException::class.java) {
            m.transitionTo(State.of("NOPE"))
        }
        assertThrows(IllegalStateException::class.java) {
            m.transitionTo(State.of("A"))
        }
        assertThrows(IllegalStateException::class.java) {
            m.transitionToNext()
        }
    }

    @Test
    fun `a pending transition is cleared by stop`() {
        val a = TestCase(State.of("A"))
        val b = TestCase(State.of("B"))
        val (m, _) = machine(a, b)
        m.start()
        m.transitionTo(State.of("B"))
        m.stop()
        m.start()
        m.update()
        assertSame(a, m.currentCase)
        assertEquals(0, b.starts)
    }

    @Test
    fun `transition by case object jumps to that case`() {
        val a = TestCase(State.of("A"))
        val b = TestCase(State.of("B"))
        val (m, _) = machine(a, b)
        m.start()
        a.transition(b)
        m.update()
        assertSame(b, m.currentCase)
    }

    @Test
    fun `advance requested from outside applies on the next update`() {
        val a = TestCase(State.of("A"))
        val b = TestCase(State.of("B"))
        val (m, _) = machine(a, b)
        m.start()
        m.transitionToNext()
        assertSame(a, m.currentCase)
        m.update()
        assertSame(b, m.currentCase)
        assertEquals(1, a.ticks)
    }

    @Test
    fun `machine can go backwards and revisit cases`() {
        val a = TestCase(State.of("A"))
        val b = TestCase(State.of("B"))
        val (m, _) = machine(a, b)
        m.start()
        a.transitionRequest = State.of("B")
        m.update()
        b.transitionRequest = State.of("A")
        m.update()
        assertSame(a, m.currentCase)
        assertEquals(2, a.starts)
        assertEquals(1, b.starts)
    }

    // ---- Built-in cases ----

    @Test
    fun `instant case with a target jumps there`() {
        var count = 0
        val instant = InstantCase(
            State.of("A"), Runnable { count++ }, State.of("C")
        )
        val b = TestCase(State.of("B"))
        val c = TestCase(State.of("C"))
        val (m, _) = machine(instant, b, c)
        m.start()
        m.update()
        assertEquals(1, count)
        assertSame(c, m.currentCase)
        assertEquals(0, b.starts)
    }

    @Test
    fun `instant case as the last case finishes the machine`() {
        var count = 0
        val (m, _) = machine(
            InstantCase(State.of("A"), Runnable { count++ })
        )
        m.start()
        m.update()
        assertEquals(1, count)
        assertTrue(m.isFinished())
    }

    @Test
    fun `instant case runs again when revisited`() {
        var count = 0
        val instant = InstantCase(State.of("A"), Runnable { count++ })
        val b = TestCase(State.of("B"))
        val (m, _) = machine(instant, b)
        m.start()
        m.update()
        assertSame(b, m.currentCase)
        m.transitionTo(State.of("A"))
        m.update()
        assertEquals(2, count)
        m.update()
        assertSame(b, m.currentCase)
    }

    @Test
    fun `print case with a target jumps there`() {
        val print = PrintCase(State.of("A"), "hello", State.of("C"))
        val b = TestCase(State.of("B"))
        val c = TestCase(State.of("C"))
        val (m, _) = machine(print, b, c)
        m.start()
        m.update()
        assertSame(c, m.currentCase)
    }

    @Test
    fun `wait case with zero millis advances on the first tick`() {
        val wait = WaitCase(State.of("A"), 0)
        val b = TestCase(State.of("B"))
        val (m, _) = machine(wait, b)
        m.start()
        m.update()
        assertSame(b, m.currentCase)
    }

    @Test
    fun `wait case timer restarts when the case is revisited`() {
        val wait = WaitCase(State.of("A"), 100)
        val b = TestCase(State.of("B"))
        val (m, clock) = machine(wait, b)
        m.start()
        clock.advanceMs(100)
        m.update()
        assertSame(b, m.currentCase)
        m.transitionTo(State.of("A"))
        m.update()
        assertSame(wait, m.currentCase)
        clock.advanceMs(99)
        m.update()
        assertSame(wait, m.currentCase)
        clock.advanceMs(1)
        m.update()
        assertSame(b, m.currentCase)
    }

    @Test
    fun `wait until case with a target jumps there when ready`() {
        var ready = false
        val wait = WaitUntilCase(
            State.of("A"), { ready }, State.of("C")
        )
        val b = TestCase(State.of("B"))
        val c = TestCase(State.of("C"))
        val (m, _) = machine(wait, b, c)
        m.start()
        m.update()
        assertSame(wait, m.currentCase)
        ready = true
        m.update()
        assertSame(c, m.currentCase)
    }

    @Test
    fun `run case action runs once per update`() {
        var count = 0
        val (m, _) = machine(RunCase(State.of("A"), Runnable { count++ }))
        m.start()
        assertEquals(0, count)
        m.update()
        m.update()
        m.update()
        assertEquals(3, count)
        assertTrue(m.isRunning())
    }

    @Test
    fun `start end case end action runs on stop and on finish`() {
        val events = ArrayList<String>()
        val case = StartEndCase(
            State.of("A"),
            Runnable { events.add("start") },
            Runnable { events.add("end") }
        )
        val (m, _) = machine(case)
        m.start()
        m.stop()
        assertEquals(listOf("start", "end"), events)
        m.start()
        m.transitionToNext()
        m.update()
        assertEquals(listOf("start", "end", "start", "end"), events)
        assertTrue(m.isFinished())
    }

    @Test
    fun `built-in cases reject null and negative arguments`() {
        assertThrows(IllegalArgumentException::class.java) {
            InstantCase(State.of("A"), null)
        }
        assertThrows(IllegalArgumentException::class.java) {
            PrintCase(State.of("A"), null)
        }
        assertThrows(IllegalArgumentException::class.java) {
            RunCase(State.of("A"), null)
        }
        assertThrows(IllegalArgumentException::class.java) {
            StartEndCase(State.of("A"), null, Runnable {})
        }
        assertThrows(IllegalArgumentException::class.java) {
            StartEndCase(State.of("A"), Runnable {}, null)
        }
        assertThrows(IllegalArgumentException::class.java) {
            WaitCase(State.of("A"), -1)
        }
        assertThrows(IllegalArgumentException::class.java) {
            WaitUntilCase(State.of("A"), null)
        }
    }

    @Test
    fun `instant case to an unknown target throws`() {
        val instant = InstantCase(
            State.of("A"), Runnable {}, State.of("NOPE")
        )
        val (m, _) = machine(instant)
        assertThrows(IllegalArgumentException::class.java) { m.start() }
    }

    @Test
    fun `captions are distinct and namespaced`() {
        val captions = listOf(
            Captions.FSM_STATE_ENTERED,
            Captions.FSM_STATE_EXITED,
            Captions.FSM_FINISHED,
            Captions.FSM_PRINT,
            Captions.FSM_STOPPED,
            Captions.FSM_START_IGNORED,
            Captions.FSM_ERROR
        )
        assertEquals(captions.size, captions.toSet().size)
        assertTrue(captions.all { it.startsWith("com.rmsftc.fsm: ") })
    }
}
