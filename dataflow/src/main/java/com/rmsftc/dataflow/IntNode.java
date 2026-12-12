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

    public static IntNode constant(int value) {
        return new IntNode(() -> value);
    }

    public IntNode mapInt(IntUnaryOperator function) {
        return new IntNode(() -> function.applyAsInt(getAsInt()));
    }

    public static IntNode combineInt(IntNode a, IntNode b, IntBinaryOperator function) {
        return new IntNode(() -> function.applyAsInt(a.getAsInt(), b.getAsInt()));
    }

    public DoubleNode toDouble() {
        return DoubleNode.source(this::getAsInt);
    }
}
