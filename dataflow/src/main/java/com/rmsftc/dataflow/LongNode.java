package com.rmsftc.dataflow;

import java.util.function.LongBinaryOperator;
import java.util.function.LongSupplier;
import java.util.function.LongUnaryOperator;

/** A {@link Node} of long, with primitive operators. */
public class LongNode extends Node<Long> {
    @Override
    public LongNode named(String name) {
        super.named(name);
        return this;
    }

    private final LongSupplier compute;

    private LongNode(LongSupplier compute) {
        this.compute = compute;
    }

    @Override
    protected Long compute() {
        return compute.getAsLong();
    }

    public long getAsLong() {
        return get();
    }

    public static LongNode source(LongSupplier supplier) {
        return new LongNode(supplier);
    }

    public static LongNode constant(long value) {
        return new LongNode(() -> value);
    }

    public LongNode mapLong(LongUnaryOperator function) {
        return new LongNode(() -> function.applyAsLong(getAsLong()));
    }

    public static LongNode combineLong(LongNode a, LongNode b, LongBinaryOperator function) {
        return new LongNode(() -> function.applyAsLong(a.getAsLong(), b.getAsLong()));
    }

    public DoubleNode toDouble() {
        return DoubleNode.source(this::getAsLong);
    }
}
