package com.rmsftc.dataflow;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * User-API pass: scalar arithmetic, Int/Long parity, Boolean
 * all/any/toggle, mapTo* family, Nodes constants, eager validation.
 */
class DataflowApiPassTest {

    @Test
    void doubleScalarArithmeticChains() {
        DataflowRuntimeImpl runtime = new DataflowRuntimeImpl();
        DoubleNode power = Nodes.doubleConstant(runtime, 0.4);
        // The motivating example: feedforward, then scale by ticks.
        assertEquals(0.005, power.plus(0.1).div(100).getAsDouble(), 1e-9);
        assertEquals(0.3, power.minus(0.1).getAsDouble(), 1e-9);
        assertEquals(0.8, power.times(2).getAsDouble(), 1e-9);
        assertEquals(0.2, power.div(2).getAsDouble(), 1e-9);
        assertEquals(0.4, Nodes.doubleConstant(runtime, 1.4).remainder(1).getAsDouble(), 1e-9);
        assertEquals(0.4, power.min(1).getAsDouble(), 1e-9);
        assertEquals(0.4, power.max(0).getAsDouble(), 1e-9);
        assertEquals(-0.4, power.negate().getAsDouble(), 1e-9);
        assertEquals(0.4, power.negate().abs().getAsDouble(), 1e-9);
        assertSame(runtime, power.plus(0.1).runtime());
    }

    @Test
    void doubleNodeArithmeticCompleted() {
        DataflowRuntimeImpl runtime = new DataflowRuntimeImpl();
        DoubleNode a = Nodes.doubleConstant(runtime, 10);
        DoubleNode b = Nodes.doubleConstant(runtime, 4);
        assertEquals(40, a.times(b).getAsDouble(), 1e-9);
        assertEquals(2.5, a.div(b).getAsDouble(), 1e-9);
        assertEquals(2, a.remainder(b).getAsDouble(), 1e-9);
        assertEquals(4, a.min(b).getAsDouble(), 1e-9);
        assertEquals(10, a.max(b).getAsDouble(), 1e-9);
        assertTrue(a.greaterThanOrEqual(10).getAsBoolean());
        assertTrue(a.lessThanOrEqual(10).getAsBoolean());
        assertFalse(a.greaterThanOrEqual(11).getAsBoolean());
    }

    @Test
    void intNodeFullParity() {
        DataflowRuntimeImpl runtime = new DataflowRuntimeImpl();
        IntNode ticks = Nodes.intConstant(runtime, 537);
        IntNode other = Nodes.intConstant(runtime, 37);
        assertEquals(574, ticks.plus(other).getAsInt());
        assertEquals(500, ticks.minus(other).getAsInt());
        assertEquals(1074, ticks.times(2).getAsInt());
        assertEquals(537 + 10, ticks.plus(10).getAsInt());
        assertEquals(527, ticks.minus(10).getAsInt());
        assertEquals(53, ticks.div(10).getAsInt());
        assertEquals(7, ticks.remainder(10).getAsInt());
        assertEquals(14, ticks.div(other).getAsInt());
        assertEquals(19, ticks.remainder(other).getAsInt());
        assertEquals(37, ticks.min(other).getAsInt());
        assertEquals(537, ticks.max(0).getAsInt());
        assertEquals(-537, ticks.negate().getAsInt());
        assertEquals(537, ticks.negate().abs().getAsInt());
        assertEquals(100, ticks.clamp(0, 100).getAsInt());
        assertEquals(0, Nodes.intConstant(runtime, -5).clamp(0, 100).getAsInt());
        assertTrue(ticks.greaterThan(500).getAsBoolean());
        assertTrue(ticks.greaterThanOrEqual(537).getAsBoolean());
        assertTrue(ticks.lessThan(600).getAsBoolean());
        assertTrue(ticks.lessThanOrEqual(537).getAsBoolean());
        assertTrue(ticks.within(540, 10).getAsBoolean());
        assertFalse(ticks.within(600, 10).getAsBoolean());
        assertTrue(ticks.within(other.plus(500), 10).getAsBoolean());
        assertEquals(537L, ticks.toLong().getAsLong());
        assertEquals(537.0, ticks.toDouble().getAsDouble(), 1e-9);
        assertSame(runtime, ticks.plus(1).runtime());
    }

    @Test
    void longNodeFullParity() {
        DataflowRuntimeImpl runtime = new DataflowRuntimeImpl();
        LongNode micros = Nodes.longConstant(runtime, 1_500_000L);
        LongNode other = Nodes.longConstant(runtime, 500_000L);
        assertEquals(2_000_000L, micros.plus(other).getAsLong());
        assertEquals(1_000_000L, micros.minus(other).getAsLong());
        assertEquals(3_000_000L, micros.times(2).getAsLong());
        assertEquals(1_500_001L, micros.plus(1).getAsLong());
        assertEquals(1_499_999L, micros.minus(1).getAsLong());
        assertEquals(1500L, micros.div(1000).getAsLong());
        assertEquals(0L, micros.remainder(1000).getAsLong());
        assertEquals(3L, micros.div(other).getAsLong());
        assertEquals(500_000L, micros.min(other).getAsLong());
        assertEquals(1_500_000L, micros.max(0).getAsLong());
        assertEquals(-1_500_000L, micros.negate().getAsLong());
        assertEquals(1_500_000L, micros.negate().abs().getAsLong());
        assertEquals(1_000_000L, micros.clamp(0, 1_000_000).getAsLong());
        assertTrue(micros.greaterThan(1_000_000).getAsBoolean());
        assertTrue(micros.lessThanOrEqual(1_500_000).getAsBoolean());
        assertTrue(micros.within(1_500_100, 200).getAsBoolean());
        assertTrue(micros.within(other.times(3), 0).getAsBoolean());
        assertEquals(1_500_000, micros.toInt().getAsInt());
        assertEquals(1_500_000.0, micros.toDouble().getAsDouble(), 1e-9);
        assertSame(runtime, micros.plus(1).runtime());
    }

    @Test
    void intLongStatefulOperators() {
        DataflowRuntimeImpl runtime = new DataflowRuntimeImpl();
        int[] raw = {10};
        IntNode ticks = Nodes.intSource(runtime, () -> raw[0]);
        IntNode delta = ticks.delta();
        DoubleNode average = ticks.movingAverage(2);
        runtime.tick();
        assertEquals(0, delta.getAsInt());
        assertEquals(10.0, average.getAsDouble(), 1e-9);
        raw[0] = 30;
        runtime.tick();
        assertEquals(20, delta.getAsInt());
        assertEquals(20.0, average.getAsDouble(), 1e-9);

        long[] rawLong = {100};
        LongNode micros = Nodes.longSource(runtime, () -> rawLong[0]);
        LongNode longDelta = micros.delta();
        runtime.tick();
        assertEquals(0, longDelta.getAsLong());
        rawLong[0] = 40;
        runtime.tick();
        assertEquals(-60, longDelta.getAsLong());
    }

    @Test
    void booleanAllAnyXor() {
        DataflowRuntimeImpl runtime = new DataflowRuntimeImpl();
        BooleanNode t = Nodes.booleanConstant(runtime, true);
        BooleanNode f = Nodes.booleanConstant(runtime, false);
        assertTrue(BooleanNode.all(t, t, t).getAsBoolean());
        assertFalse(BooleanNode.all(t, f, t).getAsBoolean());
        assertTrue(BooleanNode.any(f, f, t).getAsBoolean());
        assertFalse(BooleanNode.any(f, f).getAsBoolean());
        assertTrue(Nodes.all(t, t).getAsBoolean());
        assertTrue(Nodes.any(f, t).getAsBoolean());
        assertTrue(t.xor(f).getAsBoolean());
        assertFalse(t.xor(t).getAsBoolean());
        assertSame(runtime, BooleanNode.all(t, f).runtime());
    }

    @Test
    void booleanToggleFlipsOnRisingEdge() {
        DataflowRuntimeImpl runtime = new DataflowRuntimeImpl();
        boolean[] button = {false};
        BooleanNode intakeOn = Nodes.booleanSource(runtime, () -> button[0]).toggle();
        runtime.tick();
        assertFalse(intakeOn.getAsBoolean());
        button[0] = true;               // press
        runtime.tick();
        assertTrue(intakeOn.getAsBoolean());
        runtime.tick();                  // held: no re-flip
        assertTrue(intakeOn.getAsBoolean());
        button[0] = false;               // release
        runtime.tick();
        assertTrue(intakeOn.getAsBoolean());
        button[0] = true;                // press again
        runtime.tick();
        assertFalse(intakeOn.getAsBoolean());
        runtime.reset();
        button[0] = false;
        runtime.tick();
        assertFalse(intakeOn.getAsBoolean());
    }

    @Test
    void booleanToggleInitialAndSelect() {
        DataflowRuntimeImpl runtime = new DataflowRuntimeImpl();
        boolean[] button = {false};
        BooleanNode on = Nodes.booleanSource(runtime, () -> button[0]).toggle(true);
        runtime.tick();
        assertTrue(on.getAsBoolean());
        assertEquals(0.1, on.mapToDouble(0.1, 0.0).getAsDouble(), 1e-9);
        assertEquals(1, on.mapToInt(1, 0).getAsInt());
        assertEquals(1L, on.mapToLong(1, 0).getAsLong());
        assertFalse(on.mapToBoolean(v -> !v).getAsBoolean());
        // select result keeps numeric operators
        assertEquals(0.2, on.mapToDouble(0.1, 0.0).plus(0.1).getAsDouble(), 1e-9);
    }

    @Test
    void mapToFamilyPreservesOperators() {
        DataflowRuntimeImpl runtime = new DataflowRuntimeImpl();
        Node<String> label = Nodes.source(runtime, () -> "1234");
        // mapToDouble result is a DoubleNode: scalar arithmetic chains.
        assertEquals(12.44, label.mapToDouble(Double::parseDouble)
                .div(100).plus(0.1).getAsDouble(), 1e-9);
        assertEquals(1235, label.mapToInt(Integer::parseInt).plus(1).getAsInt());
        assertEquals(12340L, label.mapToLong(Long::parseLong).times(10).getAsLong());
        assertTrue(label.mapToBoolean(s -> s.length() > 3)
                .and(Nodes.booleanConstant(runtime, true)).getAsBoolean());

        DoubleNode speed = Nodes.doubleConstant(runtime, 42.9);
        assertEquals(43, speed.mapToInt(v -> (int) Math.round(v)).plus(0).getAsInt());
        assertEquals(42L, speed.mapToLong(Double::longValue).getAsLong());
        assertTrue(speed.mapToBoolean(v -> v > 40).negate().negate().getAsBoolean());
        assertEquals(43.9, speed.mapToDouble(v -> v + 1).getAsDouble(), 1e-9);

        IntNode ticks = Nodes.intConstant(runtime, 537);
        assertEquals(0.537, ticks.mapToDouble(v -> v / 1000.0).getAsDouble(), 1e-9);
        assertEquals(5370L, ticks.mapToLong(v -> v * 10L).getAsLong());
        assertTrue(ticks.mapToBoolean(v -> v > 500).getAsBoolean());
        assertEquals(538, ticks.mapToInt(v -> v + 1).getAsInt());

        LongNode micros = Nodes.longConstant(runtime, 1_500_000L);
        assertEquals(1500, micros.mapToInt(v -> (int) (v / 1000)).getAsInt());
        assertEquals(1.5, micros.mapToDouble(v -> v / 1_000_000.0).getAsDouble(), 1e-9);
        assertTrue(micros.mapToBoolean(v -> v > 0).getAsBoolean());
        assertSame(runtime, label.mapToDouble(Double::parseDouble).runtime());
    }

    @Test
    void nodesConstants() {
        DataflowRuntimeImpl runtime = new DataflowRuntimeImpl();
        assertEquals("x", Nodes.constant("x").get());
        assertEquals("x", Nodes.constant(runtime, "x").get());
        assertEquals(1.5, Nodes.doubleConstant(1.5).getAsDouble(), 1e-9);
        assertTrue(Nodes.booleanConstant(true).getAsBoolean());
        assertEquals(3, Nodes.intConstant(3).getAsInt());
        assertEquals(4L, Nodes.longConstant(4).getAsLong());
        assertEquals(1.5, Nodes.doubleConstant(runtime, 1.5).getAsDouble(), 1e-9);
        assertFalse(Nodes.booleanConstant(runtime, false).getAsBoolean());
        assertEquals(3, Nodes.intConstant(runtime, 3).getAsInt());
        assertEquals(4L, Nodes.longConstant(runtime, 4).getAsLong());
        assertSame(runtime, Nodes.intConstant(runtime, 3).runtime());
        // constants compose with operators and each other
        assertEquals(2.5, Nodes.doubleConstant(runtime, 1.5)
                .plus(Nodes.doubleConstant(runtime, 1)).getAsDouble(), 1e-9);
    }

    @Test
    void onChangeFiresAndKeepsType() {
        DataflowRuntimeImpl runtime = new DataflowRuntimeImpl();
        double[] raw = {1};
        List<Double> seen = new ArrayList<>();
        DoubleNode node = Nodes.doubleSource(runtime, () -> raw[0])
                .onChange(seen::add);
        runtime.tick();
        raw[0] = 2;
        runtime.tick();
        runtime.tick(); // unchanged: no extra call
        assertEquals(2, seen.size());
        assertEquals(2.0, seen.get(1), 1e-9);
        assertSame(node, node.onChange(v -> { }));
    }

    @Test
    void doubleDelta() {
        DataflowRuntimeImpl runtime = new DataflowRuntimeImpl();
        double[] raw = {5};
        DoubleNode delta = Nodes.doubleSource(runtime, () -> raw[0]).delta();
        runtime.tick();
        assertEquals(0, delta.getAsDouble(), 1e-9);
        raw[0] = 8.5;
        runtime.tick();
        assertEquals(3.5, delta.getAsDouble(), 1e-9);
    }

    @Test
    void clampValidationNamesValuesAndFix() {
        DataflowRuntimeImpl runtime = new DataflowRuntimeImpl();
        DoubleNode node = Nodes.doubleConstant(runtime, 3);
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> node.clamp(5, 1));
        assertTrue(e.getMessage().contains("5.0"), e.getMessage());
        assertTrue(e.getMessage().contains("1.0"), e.getMessage());
        assertTrue(e.getMessage().contains("clamp(1.0, 5.0)"), e.getMessage());
        assertThrows(IllegalArgumentException.class,
                () -> Nodes.intConstant(runtime, 3).clamp(5, 1));
        assertThrows(IllegalArgumentException.class,
                () -> Nodes.longConstant(runtime, 3).clamp(5, 1));
        assertThrows(IllegalArgumentException.class,
                () -> node.clamp(Double.NaN, 1));
    }

    @Test
    void durationWindowAndScalarValidation() {
        DataflowRuntimeImpl runtime = new DataflowRuntimeImpl();
        DoubleNode node = Nodes.doubleConstant(runtime, 3);
        BooleanNode flag = Nodes.booleanConstant(runtime, true);
        assertThrows(IllegalArgumentException.class, () -> flag.debounce(-100));
        assertThrows(IllegalArgumentException.class, () -> node.movingAverage(0));
        assertThrows(IllegalArgumentException.class, () -> node.movingAverage(-2));
        assertThrows(IllegalArgumentException.class,
                () -> Nodes.intConstant(runtime, 1).movingAverage(0));
        assertThrows(IllegalArgumentException.class, () -> node.lowPass(0));
        assertThrows(IllegalArgumentException.class, () -> node.lowPass(1.5));
        assertThrows(IllegalArgumentException.class, () -> node.lowPass(Double.NaN));
        assertThrows(IllegalArgumentException.class, () -> node.rateLimit(-1));
        assertThrows(IllegalArgumentException.class, () -> node.within(3, -0.1));
        assertThrows(IllegalArgumentException.class,
                () -> Nodes.intConstant(runtime, 1).within(1, -1));
        assertThrows(IllegalArgumentException.class, () -> node.div(0));
        assertThrows(IllegalArgumentException.class,
                () -> Nodes.intConstant(runtime, 1).div(0));
        assertThrows(IllegalArgumentException.class,
                () -> Nodes.longConstant(runtime, 1).remainder(0));
        assertThrows(IllegalArgumentException.class, () -> node.plus(Double.NaN));
        assertThrows(IllegalArgumentException.class, () -> node.greaterThan(Double.NaN));
        assertThrows(IllegalArgumentException.class,
                () -> node.pid(node, Double.NaN, 0, 0));
        // boundary values are fine
        flag.debounce(0);
        node.movingAverage(1);
        node.lowPass(1);
        node.rateLimit(0);
        node.within(3, 0);
    }

    @Test
    void nullValidation() {
        DataflowRuntimeImpl runtime = new DataflowRuntimeImpl();
        DoubleNode node = Nodes.doubleConstant(runtime, 3);
        assertThrows(NullPointerException.class, () -> node.plus((DoubleNode) null));
        assertThrows(NullPointerException.class, () -> node.mapDouble(null));
        assertThrows(NullPointerException.class, () -> node.hold(null));
        assertThrows(NullPointerException.class, () -> node.pid(null, 1, 0, 0));
        assertThrows(NullPointerException.class, () -> Nodes.doubleSource(null));
        assertThrows(NullPointerException.class, () -> Nodes.intSource(runtime, null));
        assertThrows(NullPointerException.class, () -> node.subscribeDouble(null));
        assertThrows(NullPointerException.class,
                () -> Nodes.intConstant(runtime, 1).subscribeInt(null));
        assertThrows(IllegalArgumentException.class, () -> BooleanNode.all());
        assertThrows(IllegalArgumentException.class, () -> BooleanNode.any());
        BooleanNode flag = Nodes.booleanConstant(runtime, true);
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> BooleanNode.all(flag, null));
        assertTrue(e.getMessage().contains("index 1"), e.getMessage());
        assertThrows(IllegalArgumentException.class, () -> node.named("  "));
        assertThrows(IllegalArgumentException.class, () -> node.named(null));
    }
}
