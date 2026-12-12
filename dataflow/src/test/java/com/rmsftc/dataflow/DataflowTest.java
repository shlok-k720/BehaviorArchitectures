package com.rmsftc.dataflow;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DataflowTest {
    @Test
    void graphComputesAndResets() {
        double[] raw = {0};
        DoubleNode smooth = Nodes.doubleSource(() -> raw[0]).lowPass(0.5).named("smooth");
        Dataflow.tick();
        smooth.getAsDouble();
        raw[0] = 100;
        Dataflow.tick();
        assertEquals(50, smooth.getAsDouble(), 0.001);
        Dataflow.reset();
        Dataflow.tick();
        assertEquals(100, smooth.getAsDouble(), 0.001);
        assertTrue(Dataflow.dump().containsKey("smooth"));
    }

    @Test
    void booleanEdges() {
        boolean[] button = {true};
        BooleanNode falling = Nodes.booleanSource(() -> button[0]).fallingEdge();
        Dataflow.tick();
        falling.getAsBoolean();
        button[0] = false;
        Dataflow.tick();
        assertTrue(falling.getAsBoolean());
    }
}
