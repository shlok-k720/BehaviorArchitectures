package com.rmsftc.dataflow

import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Kotlin layer: factories, operators, and the runtime overloads. */
class DataflowKtTest {

    @AfterEach
    fun tearDown() {
        Dataflow.reset()
    }

    @Test
    fun `kotlin factories and value`() {
        var raw = 3.0
        val distance = node { raw }
        Dataflow.tick()
        assertEquals(3.0, distance.value, 0.001)
        raw = 4.0
        Dataflow.tick()
        assertEquals(4.0, distance.value, 0.001)
        assertEquals(9.0, constantNode(9.0).value, 0.001)

        var flag = true
        val ready = booleanNode { flag }
        Dataflow.tick()
        assertTrue(ready.value)
        flag = false
        Dataflow.tick()
        assertFalse(ready.value)
    }

    @Test
    fun `kotlin operators`() {
        val runtime = DataflowRuntimeImpl()
        val a = constantNode(runtime, 10.0)
        val b = constantNode(runtime, 4.0)
        assertEquals(14.0, (a + b).value, 0.001)
        assertEquals(6.0, (a - b).value, 0.001)
        assertEquals(25.0, (a * 2.5).value, 0.001)
        assertEquals(-10.0, (-a).value, 0.001)

        val t = booleanNode(runtime) { true }
        val f = booleanNode(runtime) { false }
        assertFalse((t and f).value)
        assertTrue((t or f).value)
        assertFalse((!t).value)
        assertTrue((!f).value)
    }

    @Test
    fun `runtime overloads build isolated graphs`() {
        val runtime = DataflowRuntimeImpl()
        var raw = 1.0
        val isolated = node(runtime) { raw }
        assertSame(runtime, isolated.runtime())
        assertEquals(1.0, isolated.value, 0.001)
        raw = 2.0
        Dataflow.tick()
        assertEquals(1.0, isolated.value, 0.001, "static tick does not advance it")
        runtime.tick()
        assertEquals(2.0, isolated.value, 0.001)
    }
}
