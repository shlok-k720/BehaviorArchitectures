package com.rmsftc.dataflow;

import com.rmsftc.dataflow.inspect.DataflowSnapshot;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class InspectorSnapshotTest {

    @Test
    void namedNodeValuesAndTickAreShown() {
        DataflowRuntimeImpl runtime = new DataflowRuntimeImpl();
        double[] raw = {3.5};
        Nodes.doubleSource(runtime, () -> raw[0]).named("shooterSpeed");
        Nodes.constant(runtime, "ready").named("state");
        runtime.tick();
        runtime.tick();

        DataflowSnapshot snap = runtime.snapshot();
        assertEquals(2, snap.getTickId());
        assertEquals(2, snap.getValues().size());
        // Sorted by name.
        assertEquals("shooterSpeed", snap.getValues().get(0).getName());
        assertEquals("3.5", snap.getValues().get(0).getValue());
        assertEquals("Double", snap.getValues().get(0).getType());
        assertEquals("state", snap.getValues().get(1).getName());
        assertEquals("ready", snap.getValues().get(1).getValue());
        assertEquals(2, snap.getNamedCount());

        // Live: change the source and tick; the next snapshot follows.
        raw[0] = 9.0;
        runtime.tick();
        assertEquals("9.0", runtime.snapshot().getValues().get(0).getValue());
    }

    @Test
    void unnamedNodesDoNotAppear() {
        DataflowRuntimeImpl runtime = new DataflowRuntimeImpl();
        Nodes.doubleSource(runtime, () -> 1.0);
        DataflowSnapshot snap = runtime.snapshot();
        assertTrue(snap.getValues().isEmpty());
        assertEquals(0, snap.getNamedCount());
    }

    @Test
    void throwingNodeDoesNotHideTheRest() {
        DataflowRuntimeImpl runtime = new DataflowRuntimeImpl();
        Nodes.source(runtime, () -> {
            throw new IllegalStateException("sensor unplugged");
        }).named("bad");
        Nodes.constant(runtime, 5).named("good");

        DataflowSnapshot snap = runtime.snapshot();
        assertEquals(2, snap.getValues().size());
        assertEquals("<error: IllegalStateException>", snap.getValues().get(0).getValue());
        assertEquals("5", snap.getValues().get(1).getValue());
    }

    @Test
    void snapshotDoesNotTick() {
        DataflowRuntimeImpl runtime = new DataflowRuntimeImpl();
        Nodes.constant(runtime, 1).named("one");
        runtime.snapshot();
        runtime.snapshot();
        assertEquals(0, runtime.tickId());
    }
}
