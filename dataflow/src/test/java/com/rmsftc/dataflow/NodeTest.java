package com.rmsftc.dataflow;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** Generic {@link Node} operators, on isolated runtimes. */
class NodeTest {

    @Test
    void sourceAndConstant() {
        DataflowRuntimeImpl runtime = new DataflowRuntimeImpl();
        Node<String> source = Node.source(runtime, () -> "hi");
        assertEquals("hi", source.get());
        assertEquals("fixed", Node.constant(runtime, "fixed").get());
        assertEquals(42, Nodes.source(runtime, () -> 42).get());
    }

    @Test
    void memoizedPerTick() {
        DataflowRuntimeImpl runtime = new DataflowRuntimeImpl();
        int[] raw = {1};
        int[] computes = {0};
        Node<Integer> node = Node.source(runtime, () -> {
            computes[0]++;
            return raw[0];
        });
        Node<Integer> doubled = node.map(v -> v * 2);

        assertEquals(1, node.get());
        raw[0] = 5;
        assertEquals(1, node.get(), "same tick: memoized value");
        assertEquals(2, doubled.get());
        assertEquals(1, computes[0], "dependency computed once per tick");

        runtime.tick();
        assertEquals(5, node.get());
        assertEquals(10, doubled.get());
        assertEquals(2, computes[0]);
    }

    @Test
    void mapAndCombine() {
        DataflowRuntimeImpl runtime = new DataflowRuntimeImpl();
        Node<Integer> a = Node.constant(runtime, 3);
        Node<Integer> b = Node.constant(runtime, 4);
        assertEquals("3", a.map(String::valueOf).get());
        assertEquals(7, Node.combine(a, b, Integer::sum).get());
        assertSame(runtime, a.map(v -> v).runtime());
        assertSame(runtime, Node.combine(a, b, Integer::sum).runtime());
    }

    @Test
    void filterHoldsLastPassingValue() {
        DataflowRuntimeImpl runtime = new DataflowRuntimeImpl();
        int[] raw = {0};
        Node<Integer> positive = Node.source(runtime, () -> raw[0])
                .filter(v -> v > 0, -1);
        assertEquals(-1, positive.get());
        raw[0] = 7;
        runtime.tick();
        assertEquals(7, positive.get());
        raw[0] = -3;
        runtime.tick();
        assertEquals(7, positive.get(), "held while filter rejects");
    }

    @Test
    void filterStateResetsWithRuntime() {
        DataflowRuntimeImpl runtime = new DataflowRuntimeImpl();
        int[] raw = {7};
        Node<Integer> positive = Node.source(runtime, () -> raw[0])
                .filter(v -> v > 0, -1);
        assertEquals(7, positive.get());
        runtime.reset();
        raw[0] = -3;
        runtime.tick();
        assertEquals(-1, positive.get(), "held value back to initial after reset");
    }

    @Test
    void distinctUntilChanged() {
        DataflowRuntimeImpl runtime = new DataflowRuntimeImpl();
        int[] raw = {1};
        Node<Integer> distinct = Node.source(runtime, () -> raw[0])
                .distinctUntilChanged();
        assertEquals(1, distinct.get());
        runtime.tick();
        assertEquals(1, distinct.get());
        raw[0] = 2;
        runtime.tick();
        assertEquals(2, distinct.get());
    }

    @Test
    void scanAccumulatesOncePerTick() {
        DataflowRuntimeImpl runtime = new DataflowRuntimeImpl();
        Node<Integer> ones = Node.constant(runtime, 1);
        Node<Integer> sum = ones.scan(10, Integer::sum);
        assertEquals(11, sum.get());
        assertEquals(11, sum.get(), "second read in same tick does not re-accumulate");
        runtime.tick();
        assertEquals(12, sum.get());
        runtime.tick();
        assertEquals(13, sum.get());
    }

    @Test
    void scanStateResetsWithRuntime() {
        DataflowRuntimeImpl runtime = new DataflowRuntimeImpl();
        Node<Integer> sum = Node.constant(runtime, 1).scan(0, Integer::sum);
        runtime.tick();
        assertEquals(1, sum.get());
        runtime.tick();
        assertEquals(2, sum.get());
        runtime.reset();
        runtime.tick();
        assertEquals(1, sum.get(), "accumulator back to seed after reset");
    }

    @Test
    void switchToFollowsCondition() {
        DataflowRuntimeImpl runtime = new DataflowRuntimeImpl();
        boolean[] useOther = {false};
        Node<String> node = Node.constant(runtime, "main")
                .switchTo(Nodes.booleanSource(runtime, () -> useOther[0]),
                        Node.constant(runtime, "other"));
        assertEquals("main", node.get());
        useOther[0] = true;
        runtime.tick();
        assertEquals("other", node.get());
        useOther[0] = false;
        runtime.tick();
        assertEquals("main", node.get());
    }

    @Test
    void subscribeFiresOnChangeOnly() {
        DataflowRuntimeImpl runtime = new DataflowRuntimeImpl();
        int[] raw = {1};
        List<Integer> seen = new ArrayList<>();
        Node.source(runtime, () -> raw[0]).subscribe(seen::add);
        runtime.tick();
        assertEquals(Arrays.asList(1), seen);
        runtime.tick();
        assertEquals(Arrays.asList(1), seen, "no change, no notification");
        raw[0] = 2;
        runtime.tick();
        assertEquals(Arrays.asList(1, 2), seen);
    }

    @Test
    void multipleSubscribersAllFire() {
        DataflowRuntimeImpl runtime = new DataflowRuntimeImpl();
        List<String> seen = new ArrayList<>();
        Node<String> node = Node.constant(runtime, "x");
        node.subscribe(v -> seen.add("a:" + v));
        node.subscribe(v -> seen.add("b:" + v));
        runtime.tick();
        assertEquals(Arrays.asList("a:x", "b:x"), seen);
    }

    @Test
    void namedRegistersForDumpAndReturnsThis() {
        DataflowRuntimeImpl runtime = new DataflowRuntimeImpl();
        Node<Integer> node = Node.constant(runtime, 9);
        assertNull(node.name());
        assertSame(node, node.named("nine"));
        assertEquals("nine", node.name());
        assertEquals(9, runtime.dump().get("nine"));
    }

    @Test
    void nullArgumentsRejected() {
        DataflowRuntimeImpl runtime = new DataflowRuntimeImpl();
        assertThrows(NullPointerException.class, () -> Node.source(null, () -> 1));
        assertThrows(NullPointerException.class, () -> Node.source(runtime, null));
        assertThrows(NullPointerException.class,
                () -> Node.constant(runtime, 1).subscribe(null));
        assertThrows(NullPointerException.class, () -> runtime.registerReset(null));
    }
}
