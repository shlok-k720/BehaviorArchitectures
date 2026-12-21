package com.rmsftc.fsm

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class InspectorSnapshotTest {

    @Test
    fun `not started machine snapshots as not running with all cases`() {
        val (m, _) = machine(TestCase(State.of("idle")), TestCase(State.of("work")))
        val snap = m.snapshot()
        assertFalse(snap.isRunning)
        assertTrue(snap.isFinished)
        assertNull(snap.currentState)
        assertEquals(-1, snap.currentIndex)
        assertEquals(listOf("idle", "work"), snap.cases.map { it.state })
        assertTrue(snap.cases.none { it.isCurrent })
    }

    @Test
    fun `running machine shows current state and marks the current case`() {
        val a = TestCase(State.of("idle"))
        val b = TestCase(State.of("work"))
        val (m, _) = machine(a, b)
        m.start()
        m.update()

        val snap = m.snapshot()
        assertTrue(snap.isRunning)
        assertFalse(snap.isFinished)
        assertEquals("idle", snap.currentState)
        assertEquals(0, snap.currentIndex)
        assertTrue(snap.cases[0].isCurrent)
        assertFalse(snap.cases[1].isCurrent)
        assertEquals("TestCase", snap.cases[0].type)
        // Snapshot does not tick.
        assertEquals(1, a.ticks)
    }

    @Test
    fun `pending transition is visible before the next update`() {
        val a = TestCase(State.of("idle"))
        val b = TestCase(State.of("work"))
        val (m, _) = machine(a, b)
        m.start()
        m.transitionTo(State.of("work"))

        val snap = m.snapshot()
        assertEquals("idle", snap.currentState)
        assertEquals("work", snap.pendingState)
        assertFalse(snap.isPendingAdvance)

        m.update()
        val after = m.snapshot()
        assertEquals("work", after.currentState)
        assertNull(after.pendingState)
    }

    @Test
    fun `finished machine snapshots as finished`() {
        val a = TestCase(State.of("only"))
        val (m, _) = machine(a)
        m.start()
        a.advanceOnExecute = true
        m.update()

        val snap = m.snapshot()
        assertFalse(snap.isRunning)
        assertTrue(snap.isFinished)
        assertNull(snap.currentState)
    }
}
