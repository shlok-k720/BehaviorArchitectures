package com.rmsftc.dataflow;

import java.util.function.IntBinaryOperator;
import java.util.function.IntSupplier;
import java.util.function.IntUnaryOperator;

/** A {@link Node} of int, with primitive operators. */
public class IntNode extends Node<Integer> {
    @Override
    public IntNode named(String name) {
        super.named(name);
        return this;
    }

    private final IntSupplier compute;

    private IntNode(IntSupplier compute) {
        this(Dataflow.runtime(), compute);
    }

    private IntNode(IDataflowRuntime runtime, IntSupplier compute) {
        super(runtime);
        this.compute = compute;
    }

    @Override
    protected Integer compute() {
        return compute.getAsInt();
    }

    public int getAsInt() {
        return get();
    }

    public static IntNode source(IntSupplier supplier) {
        return new IntNode(supplier);
    }

    /** A source node on {@code runtime}; derived nodes stay on it. */
    public static IntNode source(IDataflowRuntime runtime, IntSupplier supplier) {
        return new IntNode(runtime, supplier);
    }

    public static IntNode constant(int value) {
        return new IntNode(() -> value);
    }

    /** A constant node on {@code runtime}. */
    public static IntNode constant(IDataflowRuntime runtime, int value) {
        return new IntNode(runtime, () -> value);
    }

    public IntNode mapInt(IntUnaryOperator function) {
        return new IntNode(runtime(), () -> function.applyAsInt(getAsInt()));
    }

    public static IntNode combineInt(IntNode a, IntNode b, IntBinaryOperator function) {
        a.requireSameRuntime(b);
        return new IntNode(a.runtime(), () -> function.applyAsInt(a.getAsInt(), b.getAsInt()));
    }

    public DoubleNode toDouble() {
        return DoubleNode.source(runtime(), this::getAsInt);
    }
}
