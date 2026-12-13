package com.rmsftc.dataflow;

import java.util.function.BooleanSupplier;
import java.util.function.DoubleSupplier;
import java.util.function.IntSupplier;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * Entry points for building dataflow graphs. The overloads without a
 * runtime build on the shared static {@link Dataflow} runtime; pass a
 * {@link DataflowRuntime} for an isolated graph (derived nodes stay on
 * that runtime — see {@link Node}).
 */
public final class Nodes {
    private Nodes() {
    }

    public static <T> Node<T> source(Supplier<T> supplier) {
        return Node.source(supplier);
    }

    public static <T> Node<T> source(IDataflowRuntime runtime, Supplier<T> supplier) {
        return Node.source(runtime, supplier);
    }

    public static DoubleNode doubleSource(DoubleSupplier supplier) {
        return DoubleNode.source(supplier);
    }

    public static DoubleNode doubleSource(IDataflowRuntime runtime, DoubleSupplier supplier) {
        return DoubleNode.source(runtime, supplier);
    }

    public static BooleanNode booleanSource(BooleanSupplier supplier) {
        return BooleanNode.source(supplier);
    }

    public static BooleanNode booleanSource(IDataflowRuntime runtime, BooleanSupplier supplier) {
        return BooleanNode.source(runtime, supplier);
    }

    public static IntNode intSource(IntSupplier supplier) {
        return IntNode.source(supplier);
    }

    public static IntNode intSource(IDataflowRuntime runtime, IntSupplier supplier) {
        return IntNode.source(runtime, supplier);
    }

    public static LongNode longSource(LongSupplier supplier) {
        return LongNode.source(supplier);
    }

    public static LongNode longSource(IDataflowRuntime runtime, LongSupplier supplier) {
        return LongNode.source(runtime, supplier);
    }
}
