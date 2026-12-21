package com.rmsftc.dataflow;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The static {@link Dataflow} facade over the shared runtime. */
class DataflowTest {

    @AfterEach
    void tearDown() {
        // The shared runtime is process-global: never leak a graph
        // (subscriptions, named nodes, resetters) into the next test.
        Dataflow.reset();
    }

    @Test
    void graphComputesAndResets() {
        double[] raw = {0};
        DoubleNode smooth = Nodes.doubleSource(() -> raw[0]).lowPass(0.5).named("smooth");
        Dataflow.tick();
        assertEquals(0, smooth.getAsDouble(), 0.001);
        raw[0] = 100;
        Dataflow.tick();
        assertEquals(50, smooth.getAsDouble(), 0.001);
        assertTrue(Dataflow.dump().containsKey("smooth"));
        assertEquals(50.0, (Double) Dataflow.dump().get("smooth"), 0.001);

        Dataflow.reset();
        // Reset is end-of-run teardown: registries are cleared, so the
        // named node is gone from dump (rebuild the graph for a new run).
        assertFalse(Dataflow.dump().containsKey("smooth"));
        Dataflow.tick();
        // The stateful lowPass was reset, so it snaps to the raw value.
        assertEquals(100, smooth.getAsDouble(), 0.001);
    }

    @Test
    void booleanEdges() {
        boolean[] button = {true};
        BooleanNode falling = Nodes.booleanSource(() -> button[0]).fallingEdge();
        Dataflow.tick();
        assertFalse(falling.getAsBoolean());
        button[0] = false;
        Dataflow.tick();
        assertTrue(falling.getAsBoolean());
        Dataflow.tick();
        assertFalse(falling.getAsBoolean());
    }

    @Test
    void tickIdAdvancesAndRuntimeIsShared() {
        long before = Dataflow.tickId();
        Dataflow.tick();
        assertEquals(before + 1, Dataflow.tickId());
        assertSame(Dataflow.runtime(), DataflowRuntime.getInstance());
        assertSame(Dataflow.runtime(), Nodes.doubleSource(() -> 1).runtime());
        assertSame(Dataflow.runtime(), Node.constant("x").runtime());
    }

    @Test
    void resetClearsSubscriptionsSoNothingTicksAfterStop() {
        double[] raw = {1};
        List<Double> seen = new ArrayList<>();
        Nodes.doubleSource(() -> raw[0]).subscribeDouble(seen::add);
        Dataflow.tick();
        assertEquals(1, seen.size());

        Dataflow.reset();
        raw[0] = 2;
        Dataflow.tick();
        Dataflow.tick();
        assertEquals(1, seen.size(), "subscription must not fire after reset");
    }

    @Test
    void resetRunsRegisteredResettersOnce() {
        int[] resets = {0};
        Dataflow.registerReset(() -> resets[0]++);
        Dataflow.reset();
        assertEquals(1, resets[0]);
        Dataflow.reset();
        assertEquals(1, resets[0], "resetters are cleared by reset, not kept");
    }

    @Test
    void dumpIsEmptyWithNoNamedNodes() {
        assertTrue(Dataflow.dump().isEmpty());
    }
}
