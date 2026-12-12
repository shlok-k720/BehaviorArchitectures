package com.rmsftc.dataflow;

import java.util.function.Supplier;
import java.util.function.BooleanSupplier;
import java.util.function.DoubleSupplier;
import java.util.function.IntSupplier;
import java.util.function.LongSupplier;

/** Entry points for building dataflow graphs. */
public final class Nodes {
    private Nodes() {
    }

    public static <T> Node<T> source(Supplier<T> supplier) {
        return Node.source(supplier);
    }

    public static DoubleNode doubleSource(DoubleSupplier supplier) {
        return DoubleNode.source(supplier);
    }

    public static BooleanNode booleanSource(BooleanSupplier supplier) {
        return BooleanNode.source(supplier);
    }

    public static IntNode intSource(IntSupplier supplier) {
        return IntNode.source(supplier);
    }

    public static LongNode longSource(LongSupplier supplier) {
        return LongNode.source(supplier);
    }
}
