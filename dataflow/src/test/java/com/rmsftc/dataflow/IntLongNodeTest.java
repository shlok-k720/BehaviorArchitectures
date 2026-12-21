package com.rmsftc.dataflow;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

/** {@link IntNode} and {@link LongNode} operators. */
class IntLongNodeTest {

    @Test
    void intSourceConstantMapCombine() {
        DataflowRuntimeImpl runtime = new DataflowRuntimeImpl();
        int[] raw = {3};
        IntNode node = Nodes.intSource(runtime, () -> raw[0]);
        assertEquals(3, node.getAsInt());
        assertSame(node, node.named("count"));
        assertEquals(3, runtime.dump().get("count"));
        assertEquals(7, IntNode.constant(runtime, 7).getAsInt());
        assertEquals(6, node.mapInt(v -> v * 2).getAsInt());
        assertEquals(10, IntNode.combineInt(node, IntNode.constant(runtime, 7),
                Integer::sum).getAsInt());
        assertSame(runtime, node.mapInt(v -> v).runtime());
    }

    @Test
    void intMemoizedPerTickAndToDouble() {
        DataflowRuntimeImpl runtime = new DataflowRuntimeImpl();
        int[] raw = {1};
        IntNode node = Nodes.intSource(runtime, () -> raw[0]);
        DoubleNode asDouble = node.toDouble();
        assertEquals(1.0, asDouble.getAsDouble(), 0.001);
        raw[0] = 2;
        assertEquals(1, node.getAsInt(), "memoized within the tick");
        runtime.tick();
        assertEquals(2, node.getAsInt());
        assertEquals(2.0, asDouble.getAsDouble(), 0.001);
        assertSame(runtime, asDouble.runtime());
    }

    @Test
    void longSourceConstantMapCombine() {
        DataflowRuntimeImpl runtime = new DataflowRuntimeImpl();
        long[] raw = {3_000_000_000L};
        LongNode node = Nodes.longSource(runtime, () -> raw[0]);
        assertEquals(3_000_000_000L, node.getAsLong());
        assertSame(node, node.named("big"));
        assertEquals(3_000_000_000L, runtime.dump().get("big"));
        assertEquals(7L, LongNode.constant(runtime, 7).getAsLong());
        assertEquals(6_000_000_000L, node.mapLong(v -> v * 2).getAsLong());
        assertEquals(3_000_000_007L, LongNode.combineLong(node,
                LongNode.constant(runtime, 7), Long::sum).getAsLong());
        assertSame(runtime, node.mapLong(v -> v).runtime());
    }

    @Test
    void longToDouble() {
        DataflowRuntimeImpl runtime = new DataflowRuntimeImpl();
        DoubleNode asDouble = LongNode.constant(runtime, 5).toDouble();
        assertEquals(5.0, asDouble.getAsDouble(), 0.001);
        assertSame(runtime, asDouble.runtime());
    }

    @Test
    void intAndLongSubscribeThroughBaseNode() {
        DataflowRuntimeImpl runtime = new DataflowRuntimeImpl();
        int[] raw = {1};
        int[] seen = {0};
        Nodes.intSource(runtime, () -> raw[0]).subscribe(v -> seen[0] = v);
        runtime.tick();
        assertEquals(1, seen[0]);
        raw[0] = 4;
        runtime.tick();
        assertEquals(4, seen[0]);
    }
}
