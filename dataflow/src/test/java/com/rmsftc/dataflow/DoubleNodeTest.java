package com.rmsftc.dataflow;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Every {@link DoubleNode} operator, on isolated runtimes. */
class DoubleNodeTest {

    private static DoubleNode source(DataflowRuntimeImpl runtime, double[] raw) {
        return Nodes.doubleSource(runtime, () -> raw[0]);
    }

    @Test
    void sourceConstantAndNamedKeepType() {
        DataflowRuntimeImpl runtime = new DataflowRuntimeImpl();
        double[] raw = {2.5};
        DoubleNode node = source(runtime, raw);
        assertEquals(2.5, node.getAsDouble(), 0.001);
        assertEquals(2.5, node.get(), 0.001);
        assertSame(node, node.named("raw"));
        assertEquals(2.5, (Double) runtime.dump().get("raw"), 0.001);
        assertEquals(7.0, DoubleNode.constant(runtime, 7).getAsDouble(), 0.001);
        assertSame(runtime, node.runtime());
    }

    @Test
    void mapCombinePlusMinusTimesClamp() {
        DataflowRuntimeImpl runtime = new DataflowRuntimeImpl();
        DoubleNode a = DoubleNode.constant(runtime, 10);
        DoubleNode b = DoubleNode.constant(runtime, 4);
        assertEquals(11, a.mapDouble(v -> v + 1).getAsDouble(), 0.001);
        assertEquals(14, DoubleNode.combineDouble(a, b, Double::sum).getAsDouble(), 0.001);
        assertEquals(14, a.plus(b).getAsDouble(), 0.001);
        assertEquals(6, a.minus(b).getAsDouble(), 0.001);
        assertEquals(25, a.times(2.5).getAsDouble(), 0.001);
        assertEquals(5, a.clamp(0, 5).getAsDouble(), 0.001);
        assertEquals(0, DoubleNode.constant(runtime, -3).clamp(0, 5).getAsDouble(), 0.001);
        assertEquals(3, DoubleNode.constant(runtime, 3).clamp(0, 5).getAsDouble(), 0.001);
        assertSame(runtime, a.plus(b).runtime());
    }

    @Test
    void comparisonsAndWithin() {
        DataflowRuntimeImpl runtime = new DataflowRuntimeImpl();
        double[] raw = {10};
        DoubleNode node = source(runtime, raw);
        assertTrue(node.greaterThan(9).getAsBoolean());
        assertFalse(node.greaterThan(10).getAsBoolean());
        assertTrue(node.lessThan(11).getAsBoolean());
        assertFalse(node.lessThan(10).getAsBoolean());
        assertTrue(node.within(10.4, 0.5).getAsBoolean());
        assertFalse(node.within(11, 0.5).getAsBoolean());
        DoubleNode target = DoubleNode.constant(runtime, 10.2);
        assertTrue(node.within(target, 0.5).getAsBoolean());
        assertFalse(node.within(target, 0.1).getAsBoolean());
        assertSame(runtime, node.greaterThan(0).runtime());
    }

    @Test
    void lowPassSmoothsAndResets() {
        DataflowRuntimeImpl runtime = new DataflowRuntimeImpl();
        double[] raw = {0};
        DoubleNode smooth = source(runtime, raw).lowPass(0.5);
        runtime.tick();
        assertEquals(0, smooth.getAsDouble(), 0.001);
        raw[0] = 100;
        runtime.tick();
        assertEquals(50, smooth.getAsDouble(), 0.001);
        runtime.tick();
        assertEquals(75, smooth.getAsDouble(), 0.001);
        runtime.reset();
        runtime.tick();
        assertEquals(100, smooth.getAsDouble(), 0.001, "reset snaps to input");
    }

    @Test
    void lowPassAlphaOneFollowsInput() {
        DataflowRuntimeImpl runtime = new DataflowRuntimeImpl();
        double[] raw = {3};
        DoubleNode node = source(runtime, raw).lowPass(1.0);
        runtime.tick();
        assertEquals(3, node.getAsDouble(), 0.001);
        raw[0] = 8;
        runtime.tick();
        assertEquals(8, node.getAsDouble(), 0.001);
    }

    @Test
    void rateLimitCapsMovement() {
        DataflowRuntimeImpl runtime = new DataflowRuntimeImpl();
        double[] raw = {0};
        // 1 unit/sec: between two immediate ticks almost no movement allowed.
        DoubleNode limited = source(runtime, raw).rateLimit(1.0);
        runtime.tick();
        assertEquals(0, limited.getAsDouble(), 0.001);
        raw[0] = 100;
        runtime.tick();
        double value = limited.getAsDouble();
        assertTrue(value >= 0 && value < 1.0,
                "rate limit should cap the jump, was " + value);
    }

    @Test
    void rateLimitWithHugeRateFollowsInput() throws InterruptedException {
        DataflowRuntimeImpl runtime = new DataflowRuntimeImpl();
        double[] raw = {0};
        DoubleNode limited = source(runtime, raw).rateLimit(1e9);
        runtime.tick();
        assertEquals(0, limited.getAsDouble(), 0.001);
        raw[0] = 42;
        Thread.sleep(2); // rateLimit uses wall-clock dt; same-ms tick moves 0
        runtime.tick();
        assertEquals(42, limited.getAsDouble(), 0.001);
    }

    @Test
    void pidProportionalTerm() {
        DataflowRuntimeImpl runtime = new DataflowRuntimeImpl();
        DoubleNode setpoint = DoubleNode.constant(runtime, 100);
        DoubleNode measurement = DoubleNode.constant(runtime, 90);
        DoubleNode output = setpoint.pid(measurement, 0.5, 0, 0);
        runtime.tick();
        assertEquals(5, output.getAsDouble(), 0.001);
        assertSame(runtime, output.runtime());
    }

    @Test
    void pidAtSetpointIsZero() {
        DataflowRuntimeImpl runtime = new DataflowRuntimeImpl();
        DoubleNode output = DoubleNode.constant(runtime, 50)
                .pid(DoubleNode.constant(runtime, 50), 1, 0, 0);
        runtime.tick();
        assertEquals(0, output.getAsDouble(), 0.001);
    }

    @Test
    void movingAverageOverWindow() {
        DataflowRuntimeImpl runtime = new DataflowRuntimeImpl();
        double[] raw = {10};
        DoubleNode average = source(runtime, raw).movingAverage(2);
        runtime.tick();
        assertEquals(10, average.getAsDouble(), 0.001);
        raw[0] = 20;
        runtime.tick();
        assertEquals(15, average.getAsDouble(), 0.001);
        raw[0] = 40;
        runtime.tick();
        assertEquals(30, average.getAsDouble(), 0.001, "oldest sample dropped");
    }

    @Test
    void movingAverageResets() {
        DataflowRuntimeImpl runtime = new DataflowRuntimeImpl();
        double[] raw = {10};
        DoubleNode average = source(runtime, raw).movingAverage(3);
        runtime.tick();
        average.getAsDouble();
        raw[0] = 20;
        runtime.tick();
        assertEquals(15, average.getAsDouble(), 0.001);
        runtime.reset();
        runtime.tick();
        assertEquals(20, average.getAsDouble(), 0.001, "samples cleared by reset");
    }

    @Test
    void holdFreezesWhileHeld() {
        DataflowRuntimeImpl runtime = new DataflowRuntimeImpl();
        double[] raw = {1};
        boolean[] hold = {false};
        DoubleNode node = source(runtime, raw)
                .hold(Nodes.booleanSource(runtime, () -> hold[0]));
        runtime.tick();
        assertEquals(1, node.getAsDouble(), 0.001);
        hold[0] = true;
        raw[0] = 9;
        runtime.tick();
        assertEquals(1, node.getAsDouble(), 0.001, "held value frozen");
        hold[0] = false;
        runtime.tick();
        assertEquals(9, node.getAsDouble(), 0.001);
    }

    @Test
    void subscribeDoubleFiresOnChange() {
        DataflowRuntimeImpl runtime = new DataflowRuntimeImpl();
        double[] raw = {1};
        List<Double> seen = new ArrayList<>();
        DoubleNode node = source(runtime, raw);
        assertSame(node, node.subscribeDouble(seen::add));
        runtime.tick();
        runtime.tick();
        raw[0] = 2;
        runtime.tick();
        assertEquals(Arrays.asList(1.0, 2.0), seen);
    }
}
