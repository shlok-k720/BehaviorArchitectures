package com.rmsftc.dataflow;

import java.util.function.Supplier;

/** Entry points for building dataflow graphs. */
public final class Nodes {
    private Nodes() {
    }

    public static <T> Node<T> source(Supplier<T> supplier) {
        return Node.source(supplier);
    }

    public static DoubleNode doubleSource(java.util.function.DoubleSupplier supplier) {
        return DoubleNode.source(supplier);
    }

    public static BooleanNode booleanSource(java.util.function.BooleanSupplier supplier) {
        return BooleanNode.source(supplier);
    }

    public static IntNode intSource(java.util.function.IntSupplier supplier) {
        return IntNode.source(supplier);
    }

    public static LongNode longSource(java.util.function.LongSupplier supplier) {
        return LongNode.source(supplier);
    }
}
