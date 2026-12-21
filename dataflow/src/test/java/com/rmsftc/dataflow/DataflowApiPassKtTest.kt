package com.rmsftc.dataflow

import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** User-API pass, Kotlin side: intNode/longNode, onChange, scalar-left operators. */
class DataflowApiPassKtTest {

    @AfterEach
    fun tearDown() {
        Dataflow.reset()
    }

    @Test
    fun `intNode and longNode factories and value`() {
        var ticks = 537
        val tickNode = intNode { ticks }
        Dataflow.tick()
        assertEquals(537, tickNode.value)
        ticks = 600
        Dataflow.tick()
        assertEquals(600, tickNode.value)

        var micros = 1_500_000L
        val microNode = longNode { micros }
        Dataflow.tick()
        assertEquals(1_500_000L, microNode.value)

        val runtime = DataflowRuntimeImpl()
        var raw = 3
        val isolated = intNode(runtime) { raw }
        assertSame(runtime, isolated.runtime())
        assertEquals(3, isolated.value)
        val isolatedLong = longNode(runtime) { 4L }
        assertEquals(4L, isolatedLong.value)
    }

    @Test
    fun `constantNode overloads`() {
        assertEquals(1.5, constantNode(1.5).value, 1e-9)
        assertTrue(constantNode(true).value)
        assertEquals(3, constantNode(3).value)
        assertEquals(4L, constantNode(4L).value)
        val runtime = DataflowRuntimeImpl()
        assertEquals(3, constantNode(runtime, 3).value)
        assertFalse(constantNode(runtime, false).value)
        assertEquals(4L, constantNode(runtime, 4L).value)
    }

    @Test
    fun `scalar arithmetic operators both sides`() {
        val runtime = DataflowRuntimeImpl()
        val power = constantNode(runtime, 0.4)
        assertEquals(0.5, (power + 0.1).value, 1e-9)
        assertEquals(0.3, (power - 0.1).value, 1e-9)
        assertEquals(0.2, (power / 2.0).value, 1e-9)
        // scalar on the left
        assertEquals(0.5, (0.1 + power).value, 1e-9)
        assertEquals(0.6, (1.0 - power).value, 1e-9)
        assertEquals(0.8, (2.0 * power).value, 1e-9)
        assertEquals(2.5, (1.0 / power).value, 1e-9)

        val ticks = constantNode(runtime, 537)
        assertEquals(547, (ticks + 10).value)
        assertEquals(53, (ticks / 10).value)
        assertEquals(547, (10 + ticks).value)
        assertEquals(-527, (10 - ticks).value)
        assertEquals(1074, (2 * ticks).value)
        assertEquals(-537, (-ticks).value)

        val micros = constantNode(runtime, 1_500_000L)
        assertEquals(1_500_001L, (micros + 1L).value)
        assertEquals(1500L, (micros / 1000L).value)
        assertEquals(1_500_001L, (1L + micros).value)
        assertEquals(3_000_000L, (2L * micros).value)
        assertEquals(-1_500_000L, (-micros).value)
    }

    @Test
    fun `onChange fires and keeps node type`() {
        val runtime = DataflowRuntimeImpl()
        var raw = 1.0
        val seen = mutableListOf<Double>()
        val node: DoubleNode = node(runtime) { raw }
            .onChange { seen.add(it) }
        runtime.tick()
        raw = 2.0
        runtime.tick()
        runtime.tick()
        assertEquals(listOf(1.0, 2.0), seen)
        // chaining keeps DoubleNode operators after onChange
        assertEquals(2.1, node.onChange { }.plus(0.1).value, 1e-9)

        var flag = false
        val flagSeen = mutableListOf<Boolean>()
        booleanNode(runtime) { flag }.onChange { flagSeen.add(it) }
        runtime.tick()
        flag = true
        runtime.tick()
        assertEquals(listOf(false, true), flagSeen)
    }

    @Test
    fun `allOf anyOf and xor`() {
        val runtime = DataflowRuntimeImpl()
        val t = constantNode(runtime, true)
        val f = constantNode(runtime, false)
        assertTrue(allOf(t, t).value)
        assertFalse(allOf(t, f).value)
        assertTrue(anyOf(f, t).value)
        assertFalse(anyOf(f, f).value)
        assertTrue((t xor f).value)
        assertFalse((t xor t).value)
    }

    @Test
    fun `mapToDouble keeps operators in kotlin`() {
        val runtime = DataflowRuntimeImpl()
        val ticks = constantNode(runtime, 537)
        val revs = ticks.mapToDouble { it / 537.0 }
        assertEquals(1.0, revs.value, 1e-9)
        assertEquals(1.1, (revs + 0.1).value, 1e-9)
        val ready = ticks.mapToBoolean { it > 500 }
        assertTrue(ready.value)
    }
}
