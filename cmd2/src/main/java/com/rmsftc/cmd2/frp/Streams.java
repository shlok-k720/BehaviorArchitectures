package com.rmsftc.cmd2.frp;

import java.util.function.BiFunction;
import java.util.function.Supplier;

/** Entry points and the tick clock for FRP streams. */
public final class Streams {
    private static long tickId = 0;

    private Streams() {
    }

    public static long tickId() {
        return tickId;
    }

    /** Advances the stream clock. Called by the scheduler every tick. */
    public static void tick() {
        tickId++;
    }

    /** A stream whose value comes from a supplier (sensor, pose, gamepad). */
    public static <T> Stream<T> source(Supplier<T> supplier) {
        return derived("source", supplier);
    }

    public static <T> Stream<T> constant(T value) {
        return derived("constant", () -> value);
    }

    static <T> Stream<T> derived(String name, Supplier<T> compute) {
        return new Stream<T>(name) {
            @Override
            protected T compute() {
                return compute.get();
            }
        };
    }

    /** Latest value of each stream, combined. */
    public static <A, B, R> Stream<R> combineLatest(Stream<A> a, Stream<B> b,
                                                    BiFunction<A, B, R> function) {
        return derived("combineLatest", () -> function.apply(a.get(), b.get()));
    }

    /** Follows {@code first} until {@code switchWhen} is true, then {@code second}. */
    public static <T> Stream<T> concat(Stream<T> first, Stream<Boolean> switchWhen,
                                       Stream<T> second) {
        return derived("concat", () -> switchWhen.get() ? second.get() : first.get());
    }
}
