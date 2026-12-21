package com.rmsftc.dataflow;

import java.util.function.BooleanSupplier;
import java.util.function.DoubleSupplier;
import java.util.function.IntSupplier;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * Entry points for building dataflow graphs. The overloads without a
 * runtime build on the shared static {@link Dataflow} runtime; pass a
 * {@link DataflowRuntimeImpl} for an isolated graph (derived nodes stay on
 * that runtime — see {@link Node}).
 *
 * <pre>
 * DoubleNode power = Nodes.doubleSource(() -&gt; motor.getPower())
 *         .plus(Nodes.doubleConstant(0.1));
 * BooleanNode ready = Nodes.all(spunUp, hasPollen);
 * </pre>
 */
public final class Nodes {
    private Nodes() {
    }

    // ---- sources ----

    public static <T> Node<T> source(Supplier<T> supplier) {
        return Node.source(supplier);
    }

    public static <T> Node<T> source(DataflowRuntime runtime, Supplier<T> supplier) {
        return Node.source(runtime, supplier);
    }

    public static DoubleNode doubleSource(DoubleSupplier supplier) {
        return DoubleNode.source(supplier);
    }

    public static DoubleNode doubleSource(DataflowRuntime runtime, DoubleSupplier supplier) {
        return DoubleNode.source(runtime, supplier);
    }

    public static BooleanNode booleanSource(BooleanSupplier supplier) {
        return BooleanNode.source(supplier);
    }

    public static BooleanNode booleanSource(DataflowRuntime runtime, BooleanSupplier supplier) {
        return BooleanNode.source(runtime, supplier);
    }

    public static IntNode intSource(IntSupplier supplier) {
        return IntNode.source(supplier);
    }

    public static IntNode intSource(DataflowRuntime runtime, IntSupplier supplier) {
        return IntNode.source(runtime, supplier);
    }

    public static LongNode longSource(LongSupplier supplier) {
        return LongNode.source(supplier);
    }

    public static LongNode longSource(DataflowRuntime runtime, LongSupplier supplier) {
        return LongNode.source(runtime, supplier);
    }

    // ---- constants ----

    /** A node that always holds {@code value}. */
    public static <T> Node<T> constant(T value) {
        return Node.constant(value);
    }

    /** A constant node on {@code runtime}. */
    public static <T> Node<T> constant(DataflowRuntime runtime, T value) {
        return Node.constant(runtime, value);
    }

    /** A {@link DoubleNode} that always holds {@code value}. */
    public static DoubleNode doubleConstant(double value) {
        return DoubleNode.constant(value);
    }

    /** A constant {@link DoubleNode} on {@code runtime}. */
    public static DoubleNode doubleConstant(DataflowRuntime runtime, double value) {
        return DoubleNode.constant(runtime, value);
    }

    /** A {@link BooleanNode} that always holds {@code value}. */
    public static BooleanNode booleanConstant(boolean value) {
        return BooleanNode.constant(value);
    }

    /** A constant {@link BooleanNode} on {@code runtime}. */
    public static BooleanNode booleanConstant(DataflowRuntime runtime, boolean value) {
        return BooleanNode.constant(runtime, value);
    }

    /** An {@link IntNode} that always holds {@code value}. */
    public static IntNode intConstant(int value) {
        return IntNode.constant(value);
    }

    /** A constant {@link IntNode} on {@code runtime}. */
    public static IntNode intConstant(DataflowRuntime runtime, int value) {
        return IntNode.constant(runtime, value);
    }

    /** A {@link LongNode} that always holds {@code value}. */
    public static LongNode longConstant(long value) {
        return LongNode.constant(value);
    }

    /** A constant {@link LongNode} on {@code runtime}. */
    public static LongNode longConstant(DataflowRuntime runtime, long value) {
        return LongNode.constant(runtime, value);
    }

    // ---- boolean combination ----

    /** True only while every given node is true; see {@link BooleanNode#all}. */
    public static BooleanNode all(BooleanNode... nodes) {
        return BooleanNode.all(nodes);
    }

    /** True while at least one given node is true; see {@link BooleanNode#any}. */
    public static BooleanNode any(BooleanNode... nodes) {
        return BooleanNode.any(nodes);
    }
}
