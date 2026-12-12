package com.rmsftc.dataflow;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * A value that updates every tick, computed from other nodes.
 * Reading a node with {@link #get()} pulls its dependencies in order;
 * each node computes at most once per tick.
 */
public abstract class Node<T> {
    private long computedAtTick = -1;
    private T value;
    private final List<Consumer<T>> subscribers = new ArrayList<>();
    private T lastNotified;
    private boolean hasNotified;

    protected abstract T compute();

    public final T get() {
        long now = Dataflow.tickId();
        if (computedAtTick != now) {
            value = compute();
            computedAtTick = now;
        }
        return value;
    }

    /** A node whose value comes from a supplier (a sensor, a pose, a clock). */
    public static <T> Node<T> source(Supplier<T> supplier) {
        return new Node<T>() {
            @Override
            protected T compute() {
                return supplier.get();
            }
        };
    }

    /** A node that always holds the same value. */
    public static <T> Node<T> constant(T value) {
        return source(() -> value);
    }

    public <R> Node<R> map(Function<T, R> function) {
        Node<T> self = this;
        return new Node<R>() {
            @Override
            protected R compute() {
                return function.apply(self.get());
            }
        };
    }

    public static <A, B, R> Node<R> combine(Node<A> a, Node<B> b,
                                            java.util.function.BiFunction<A, B, R> function) {
        return new Node<R>() {
            @Override
            protected R compute() {
                return function.apply(a.get(), b.get());
            }
        };
    }

    /** Holds the last value that passed the filter; initial until one does. */
    public Node<T> filter(java.util.function.Predicate<T> predicate, T initial) {
        Node<T> self = this;
        return new Node<T>() {
            private T held = initial;

            @Override
            protected T compute() {
                T current = self.get();
                if (predicate.test(current)) {
                    held = current;
                }
                return held;
            }
        };
    }

    /** Only reports a new value when it differs from the previous tick's. */
    public Node<T> distinctUntilChanged() {
        Node<T> self = this;
        return new Node<T>() {
            private T previous;
            private boolean first = true;

            @Override
            protected T compute() {
                T current = self.get();
                if (first || !Objects.equals(current, previous)) {
                    previous = current;
                    first = false;
                }
                return previous;
            }
        };
    }

    /**
     * Calls {@code consumer} during {@link Dataflow#tick()} whenever this
     * node's value changes. For writing to hardware: motors, servos, LEDs.
     */
    public Node<T> subscribe(Consumer<T> consumer) {
        subscribers.add(consumer);
        Dataflow.registerSubscription(this);
        return this;
    }

    void evaluateSubscription() {
        T current = get();
        if (!hasNotified || !Objects.equals(current, lastNotified)) {
            lastNotified = current;
            hasNotified = true;
            for (Consumer<T> subscriber : subscribers) {
                subscriber.accept(current);
            }
        }
    }
}
