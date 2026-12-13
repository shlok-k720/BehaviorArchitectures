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
        this(Dataflow.runtime(), compute);
    }

    private LongNode(IDataflowRuntime runtime, LongSupplier compute) {
        super(runtime);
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

    /** A source node on {@code runtime}; derived nodes stay on it. */
    public static LongNode source(IDataflowRuntime runtime, LongSupplier supplier) {
        return new LongNode(runtime, supplier);
    }

    public static LongNode constant(long value) {
        return new LongNode(() -> value);
    }

    /** A constant node on {@code runtime}. */
    public static LongNode constant(IDataflowRuntime runtime, long value) {
        return new LongNode(runtime, () -> value);
    }

    public LongNode mapLong(LongUnaryOperator function) {
        return new LongNode(runtime(), () -> function.applyAsLong(getAsLong()));
    }

    public static LongNode combineLong(LongNode a, LongNode b, LongBinaryOperator function) {
        a.requireSameRuntime(b);
        return new LongNode(a.runtime(), () -> function.applyAsLong(a.getAsLong(), b.getAsLong()));
    }

    public DoubleNode toDouble() {
        return DoubleNode.source(runtime(), this::getAsLong);
    }
}
