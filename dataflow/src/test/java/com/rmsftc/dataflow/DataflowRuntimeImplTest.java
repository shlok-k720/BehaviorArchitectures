package com.rmsftc.dataflow;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Runtime isolation and reset/leak behavior: an instance graph must not
 * be ticked, reset, or retained by the static facade or another runtime.
 */
class DataflowRuntimeImplTest {

    @Test
    void tickingOneRuntimeDoesNotAdvanceAnother() {
        DataflowRuntimeImpl a = new DataflowRuntimeImpl();
        DataflowRuntimeImpl b = new DataflowRuntimeImpl();
        int[] raw = {1};
        DoubleNode nodeA = Nodes.doubleSource(a, () -> raw[0]);
        DoubleNode nodeB = Nodes.doubleSource(b, () -> raw[0]);
        assertEquals(1, nodeA.getAsDouble(), 0.001);
        assertEquals(1, nodeB.getAsDouble(), 0.001);

        raw[0] = 2;
        a.tick();
        assertEquals(2, nodeA.getAsDouble(), 0.001);
        assertEquals(1, nodeB.getAsDouble(), 0.001,
                "b was not ticked, so its memoized value stands");
        b.tick();
        assertEquals(2, nodeB.getAsDouble(), 0.001);
    }

    @Test
    void subscriptionsFireOnlyOnTheirRuntime() {
        DataflowRuntimeImpl a = new DataflowRuntimeImpl();
        DataflowRuntimeImpl b = new DataflowRuntimeImpl();
        List<Double> seenA = new ArrayList<>();
        List<Double> seenB = new ArrayList<>();
        Nodes.doubleSource(a, () -> 1).subscribeDouble(seenA::add);
        Nodes.doubleSource(b, () -> 2).subscribeDouble(seenB::add);

        a.tick();
        assertEquals(1, seenA.size());
        assertTrue(seenB.isEmpty());
        b.tick();
        assertEquals(1, seenB.size());
    }

    @Test
    void resetClearsAllRegistries() {
        DataflowRuntimeImpl runtime = new DataflowRuntimeImpl();
        DoubleNode node = Nodes.doubleSource(runtime, () -> 1).lowPass(0.5);
        node.named("smooth").subscribeDouble(v -> { });
        runtime.registerReset(() -> { });
        assertEquals(1, runtime.namedCount());
        assertEquals(1, runtime.subscribedCount());
        assertTrue(runtime.resetterCount() >= 2, "lowPass + manual resetter");

        runtime.reset();
        assertEquals(0, runtime.namedCount());
        assertEquals(0, runtime.subscribedCount());
        assertEquals(0, runtime.resetterCount());
        assertTrue(runtime.dump().isEmpty());
    }

    @Test
    void resetOfOneRuntimeLeavesAnotherIntact() {
        DataflowRuntimeImpl a = new DataflowRuntimeImpl();
        DataflowRuntimeImpl b = new DataflowRuntimeImpl();
        List<Double> seenB = new ArrayList<>();
        Nodes.doubleSource(a, () -> 1).named("a").subscribeDouble(v -> { });
        Nodes.doubleSource(b, () -> 2).named("b").subscribeDouble(seenB::add);
        int[] resetsB = {0};
        b.registerReset(() -> resetsB[0]++);

        a.reset();
        assertTrue(a.dump().isEmpty());
        assertEquals(2.0, (Double) b.dump().get("b"), 0.001);
        b.tick();
        assertEquals(1, seenB.size(), "b's subscription survived a's reset");
        b.reset();
        assertEquals(1, resetsB[0]);
    }

    @Test
    void everyResetterRunsEvenWhenOneThrowsAndRegistriesStillClear() {
        DataflowRuntimeImpl runtime = new DataflowRuntimeImpl();
        int[] ran = {0};
        runtime.registerReset(() -> {
            ran[0]++;
            throw new IllegalStateException("boom");
        });
        runtime.registerReset(() -> ran[0]++);
        Nodes.doubleSource(runtime, () -> 1).named("x").subscribeDouble(v -> { });

        IllegalStateException thrown =
                assertThrows(IllegalStateException.class, runtime::reset);
        assertEquals("boom", thrown.getMessage());
        assertEquals(2, ran[0], "second resetter still ran");
        assertEquals(0, runtime.resetterCount());
        assertEquals(0, runtime.namedCount());
        assertEquals(0, runtime.subscribedCount());
    }

    @Test
    void tickIdIsMonotonicAcrossReset() {
        DataflowRuntimeImpl runtime = new DataflowRuntimeImpl();
        runtime.tick();
        runtime.tick();
        long before = runtime.tickId();
        runtime.reset();
        assertEquals(before, runtime.tickId(),
                "tick id must not rewind (memoized values would look current)");
        runtime.tick();
        assertEquals(before + 1, runtime.tickId());
    }

    @Test
    void dumpReadsCurrentValues() {
        DataflowRuntimeImpl runtime = new DataflowRuntimeImpl();
        double[] raw = {1};
        Nodes.doubleSource(runtime, () -> raw[0]).named("raw");
        Nodes.booleanSource(runtime, () -> true).named("flag");
        Map<String, Object> dump = runtime.dump();
        assertEquals(1.0, (Double) dump.get("raw"), 0.001);
        assertEquals(Boolean.TRUE, dump.get("flag"));
        raw[0] = 5;
        runtime.tick();
        assertEquals(5.0, (Double) runtime.dump().get("raw"), 0.001);
    }

    @Test
    void registeringSameNodeTwiceDoesNotDuplicate() {
        DataflowRuntimeImpl runtime = new DataflowRuntimeImpl();
        DoubleNode node = Nodes.doubleSource(runtime, () -> 1);
        node.named("x");
        node.named("x");
        List<Double> seen = new ArrayList<>();
        node.subscribeDouble(seen::add);
        // A second consumer on the same node: one registry entry, both fire.
        node.subscribeDouble(seen::add);
        assertEquals(1, runtime.namedCount());
        assertEquals(1, runtime.subscribedCount());
        runtime.tick();
        assertEquals(2, seen.size());
    }

    @Test
    void derivedNodesInheritRuntimeAcrossTypes() {
        DataflowRuntimeImpl runtime = new DataflowRuntimeImpl();
        DoubleNode d = Nodes.doubleSource(runtime, () -> 10);
        assertSame(runtime, d.lowPass(0.5).runtime());
        assertSame(runtime, d.greaterThan(1).runtime());
        assertSame(runtime, d.greaterThan(1).debounce(0).runtime());
        assertSame(runtime, d.map(v -> v).runtime());
        assertSame(runtime, d.scan(0.0, Double::sum).runtime());
        assertSame(runtime, Nodes.intSource(runtime, () -> 1).toDouble().runtime());
        assertSame(runtime, Nodes.longSource(runtime, () -> 1).toDouble().runtime());
        assertSame(runtime, Nodes.booleanSource(runtime, () -> true).negate().runtime());
        assertSame(runtime, Nodes.source(runtime, () -> "s").runtime());
    }

    @Test
    void combiningNodesFromDifferentRuntimesThrows() {
        DataflowRuntimeImpl a = new DataflowRuntimeImpl();
        DataflowRuntimeImpl b = new DataflowRuntimeImpl();
        DoubleNode da = Nodes.doubleSource(a, () -> 1);
        DoubleNode db = Nodes.doubleSource(b, () -> 2);
        BooleanNode ba = Nodes.booleanSource(a, () -> true);
        BooleanNode bb = Nodes.booleanSource(b, () -> true);

        assertThrows(IllegalArgumentException.class, () -> da.plus(db));
        assertThrows(IllegalArgumentException.class,
                () -> DoubleNode.combineDouble(da, db, Double::sum));
        assertThrows(IllegalArgumentException.class, () -> da.within(db, 1));
        assertThrows(IllegalArgumentException.class, () -> da.pid(db, 1, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> da.hold(bb));
        assertThrows(IllegalArgumentException.class, () -> ba.and(bb));
        assertThrows(IllegalArgumentException.class, () -> ba.or(bb));
        assertThrows(IllegalArgumentException.class,
                () -> Node.combine(da, db, Double::sum));
        assertThrows(IllegalArgumentException.class,
                () -> da.switchTo(bb, da));
        assertThrows(IllegalArgumentException.class,
                () -> IntNode.combineInt(Nodes.intSource(a, () -> 1),
                        Nodes.intSource(b, () -> 2), Integer::sum));
        assertThrows(IllegalArgumentException.class,
                () -> LongNode.combineLong(Nodes.longSource(a, () -> 1),
                        Nodes.longSource(b, () -> 2), Long::sum));
        // Mixing an isolated graph with the shared static graph also throws.
        assertThrows(IllegalArgumentException.class,
                () -> da.plus(Nodes.doubleSource(() -> 3)));
    }

    @Test
    void customRuntimeWithoutRegistrySupportFailsLoudly() {
        DataflowRuntime bare = new DataflowRuntime() {
            private long tick;

            @Override public long tickId() { return tick; }
            @Override public void tick() { tick++; }
            @Override public void registerReset(Runnable resetter) { }
            @Override public void reset() { }
            @Override public Map<String, Object> dump() {
                return java.util.Collections.emptyMap();
            }
        };
        DoubleNode node = Nodes.doubleSource(bare, () -> 1);
        assertEquals(1, node.getAsDouble(), 0.001, "plain reads work on any runtime");
        assertThrows(UnsupportedOperationException.class, () -> node.named("x"));
        assertThrows(UnsupportedOperationException.class,
                () -> node.subscribeDouble(v -> { }));
    }

    @Test
    void graphRebuiltAfterResetWorks() {
        DataflowRuntimeImpl runtime = new DataflowRuntimeImpl();
        double[] raw = {1};
        List<Double> seen = new ArrayList<>();
        Nodes.doubleSource(runtime, () -> raw[0]).named("raw")
                .subscribeDouble(seen::add);
        runtime.tick();
        assertEquals(1, seen.size());

        runtime.reset();
        // Next OpMode run: fresh graph on the same runtime object.
        raw[0] = 2;
        Nodes.doubleSource(runtime, () -> raw[0]).named("raw")
                .subscribeDouble(seen::add);
        runtime.tick();
        assertEquals(2, seen.size());
        assertEquals(2.0, seen.get(1), 0.001);
        assertEquals(2.0, (Double) runtime.dump().get("raw"), 0.001);
        assertFalse(runtime.dump().isEmpty());
    }
}
