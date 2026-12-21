package com.rmsftc.dataflow;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Every {@link BooleanNode} operator, on isolated runtimes. */
class BooleanNodeTest {

    private static BooleanNode source(DataflowRuntimeImpl runtime, boolean[] raw) {
        return Nodes.booleanSource(runtime, () -> raw[0]);
    }

    @Test
    void sourceConstantAndNamedKeepType() {
        DataflowRuntimeImpl runtime = new DataflowRuntimeImpl();
        boolean[] raw = {true};
        BooleanNode node = source(runtime, raw);
        assertTrue(node.getAsBoolean());
        assertSame(node, node.named("flag"));
        assertEquals(Boolean.TRUE, runtime.dump().get("flag"));
        assertFalse(BooleanNode.constant(runtime, false).getAsBoolean());
        assertSame(runtime, node.runtime());
    }

    @Test
    void andOrNegateTruthTable() {
        DataflowRuntimeImpl runtime = new DataflowRuntimeImpl();
        BooleanNode t = BooleanNode.constant(runtime, true);
        BooleanNode f = BooleanNode.constant(runtime, false);
        assertTrue(t.and(t).getAsBoolean());
        assertFalse(t.and(f).getAsBoolean());
        assertFalse(f.and(t).getAsBoolean());
        assertFalse(f.and(f).getAsBoolean());
        assertTrue(t.or(f).getAsBoolean());
        assertTrue(f.or(t).getAsBoolean());
        assertFalse(f.or(f).getAsBoolean());
        assertFalse(t.negate().getAsBoolean());
        assertTrue(f.negate().getAsBoolean());
        assertSame(runtime, t.and(f).runtime());
        assertSame(runtime, t.negate().runtime());
    }

    @Test
    void debounceZeroMillisIsImmediate() {
        DataflowRuntimeImpl runtime = new DataflowRuntimeImpl();
        boolean[] raw = {false};
        BooleanNode debounced = source(runtime, raw).debounce(0);
        runtime.tick();
        assertFalse(debounced.getAsBoolean());
        raw[0] = true;
        runtime.tick();
        assertTrue(debounced.getAsBoolean());
    }

    @Test
    void debounceLongMillisStaysFalseAndDropsWithInput() {
        DataflowRuntimeImpl runtime = new DataflowRuntimeImpl();
        boolean[] raw = {true};
        BooleanNode debounced = source(runtime, raw).debounce(60_000);
        runtime.tick();
        assertFalse(debounced.getAsBoolean(), "not held long enough yet");
        raw[0] = false;
        runtime.tick();
        assertFalse(debounced.getAsBoolean());
        raw[0] = true;
        runtime.tick();
        assertFalse(debounced.getAsBoolean(), "timer restarted when input dropped");
    }

    @Test
    void risingEdgeFiresOnce() {
        DataflowRuntimeImpl runtime = new DataflowRuntimeImpl();
        boolean[] raw = {false};
        BooleanNode edge = source(runtime, raw).risingEdge();
        runtime.tick();
        assertFalse(edge.getAsBoolean());
        raw[0] = true;
        runtime.tick();
        assertTrue(edge.getAsBoolean());
        runtime.tick();
        assertFalse(edge.getAsBoolean(), "held true is not another edge");
        raw[0] = false;
        runtime.tick();
        assertFalse(edge.getAsBoolean());
        raw[0] = true;
        runtime.tick();
        assertTrue(edge.getAsBoolean());
    }

    @Test
    void fallingEdgeFiresOnce() {
        DataflowRuntimeImpl runtime = new DataflowRuntimeImpl();
        boolean[] raw = {true};
        BooleanNode edge = source(runtime, raw).fallingEdge();
        runtime.tick();
        assertFalse(edge.getAsBoolean());
        raw[0] = false;
        runtime.tick();
        assertTrue(edge.getAsBoolean());
        runtime.tick();
        assertFalse(edge.getAsBoolean());
    }

    @Test
    void changedFiresOnEitherEdge() {
        DataflowRuntimeImpl runtime = new DataflowRuntimeImpl();
        boolean[] raw = {false};
        BooleanNode changed = source(runtime, raw).changed();
        runtime.tick();
        assertFalse(changed.getAsBoolean());
        raw[0] = true;
        runtime.tick();
        assertTrue(changed.getAsBoolean());
        runtime.tick();
        assertFalse(changed.getAsBoolean());
        raw[0] = false;
        runtime.tick();
        assertTrue(changed.getAsBoolean());
    }

    @Test
    void edgeStateResetsWithRuntime() {
        DataflowRuntimeImpl runtime = new DataflowRuntimeImpl();
        boolean[] raw = {true};
        BooleanNode edge = source(runtime, raw).risingEdge();
        runtime.tick();
        assertTrue(edge.getAsBoolean());
        runtime.reset();
        runtime.tick();
        assertTrue(edge.getAsBoolean(),
                "previous=false after reset, so held-true is a fresh rising edge");
    }

    @Test
    void subscribeBooleanFiresOnChange() {
        DataflowRuntimeImpl runtime = new DataflowRuntimeImpl();
        boolean[] raw = {false};
        List<Boolean> seen = new ArrayList<>();
        BooleanNode node = source(runtime, raw);
        assertSame(node, node.subscribeBoolean(seen::add));
        runtime.tick();
        runtime.tick();
        raw[0] = true;
        runtime.tick();
        assertEquals(Arrays.asList(false, true), seen);
    }
}
