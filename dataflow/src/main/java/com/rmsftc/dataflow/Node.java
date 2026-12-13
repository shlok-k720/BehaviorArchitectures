package com.rmsftc.dataflow;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.function.ToDoubleFunction;
import java.util.function.ToIntFunction;
import java.util.function.ToLongFunction;

/**
 * A value that updates every tick, computed from other nodes.
 * Reading a node with {@link #get()} pulls its dependencies in order;
 * each node computes at most once per tick.
 *
 * <p>Every node belongs to exactly one {@link IDataflowRuntime}: the
 * shared static {@link Dataflow} runtime by default, or the runtime
 * passed to a factory overload such as
 * {@code Nodes.doubleSource(runtime, supplier)}. Derived nodes
 * ({@link #map}, {@code lowPass}, {@code and}, ...) inherit their
 * parent's runtime, and combining nodes from two runtimes throws
 * {@link IllegalArgumentException} — tick and reset the runtime the
 * graph was built on, not the static facade, for an isolated graph.
 */
public abstract class Node<T> {
    private final IDataflowRuntime runtime;
    private long computedAtTick = -1;
    private T value;
    private final List<Consumer<T>> subscribers = new ArrayList<>();
    private T lastNotified;
    private boolean hasNotified;
    private String name;

    /** A node on the shared static {@link Dataflow} runtime. */
    protected Node() {
        this(Dataflow.runtime());
    }

    /** A node on {@code runtime} (for isolated graphs; see class docs). */
    protected Node(IDataflowRuntime runtime) {
        this.runtime = Objects.requireNonNull(runtime, "runtime");
    }

    /** The runtime this node ticks, subscribes, and resets with. */
    public final IDataflowRuntime runtime() {
        return runtime;
    }

    /** Names this node for its runtime's {@code dump()} telemetry. Returns this. */
    public Node<T> named(String name) {
        this.name = Checks.name(name, "node");
        runtime.registerNamed(this);
        return this;
    }

    public String name() {
        return name;
    }

    protected abstract T compute();

    public final T get() {
        long now = runtime.tickId();
        if (computedAtTick != now) {
            value = compute();
            computedAtTick = now;
        }
        return value;
    }

    /** A node whose value comes from a supplier (a sensor, a pose, a clock). */
    public static <T> Node<T> source(Supplier<T> supplier) {
        return source(Dataflow.runtime(), supplier);
    }

    /** A source node on {@code runtime}; see the class docs on isolation. */
    public static <T> Node<T> source(IDataflowRuntime runtime, Supplier<T> supplier) {
        Objects.requireNonNull(supplier, "supplier");
        return new Node<T>(runtime) {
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

    /** A constant node on {@code runtime}. */
    public static <T> Node<T> constant(IDataflowRuntime runtime, T value) {
        return source(runtime, () -> value);
    }

    public <R> Node<R> map(Function<T, R> function) {
        Checks.nonNull(function, "map function");
        Node<T> self = this;
        return new Node<R>(runtime) {
            @Override
            protected R compute() {
                return function.apply(self.get());
            }
        };
    }

    public static <A, B, R> Node<R> combine(Node<A> a, Node<B> b,
                                            BiFunction<A, B, R> function) {
        Checks.nonNull(a, "first node");
        Checks.nonNull(b, "second node");
        Checks.nonNull(function, "combine function");
        a.requireSameRuntime(b);
        return new Node<R>(a.runtime) {
            @Override
            protected R compute() {
                return function.apply(a.get(), b.get());
            }
        };
    }

    /**
     * Maps to a {@link DoubleNode}, so the result keeps the primitive
     * operators ({@code plus}, {@code clamp}, {@code lowPass}, ...)
     * instead of dropping to a plain {@code Node<Double>}:
     * {@code pose.mapToDouble(Pose::x).plus(0.1)}.
     */
    public DoubleNode mapToDouble(ToDoubleFunction<? super T> function) {
        Checks.nonNull(function, "mapToDouble function");
        Node<T> self = this;
        return DoubleNode.source(runtime, () -> function.applyAsDouble(self.get()));
    }

    /** Maps to an {@link IntNode}; see {@link #mapToDouble}. */
    public IntNode mapToInt(ToIntFunction<? super T> function) {
        Checks.nonNull(function, "mapToInt function");
        Node<T> self = this;
        return IntNode.source(runtime, () -> function.applyAsInt(self.get()));
    }

    /** Maps to a {@link LongNode}; see {@link #mapToDouble}. */
    public LongNode mapToLong(ToLongFunction<? super T> function) {
        Checks.nonNull(function, "mapToLong function");
        Node<T> self = this;
        return LongNode.source(runtime, () -> function.applyAsLong(self.get()));
    }

    /** Maps to a {@link BooleanNode}; see {@link #mapToDouble}. */
    public BooleanNode mapToBoolean(Predicate<? super T> function) {
        Checks.nonNull(function, "mapToBoolean function");
        Node<T> self = this;
        return BooleanNode.source(runtime, () -> function.test(self.get()));
    }

    /** Holds the last value that passed the filter; initial until one does. */
    public Node<T> filter(Predicate<T> predicate, T initial) {
        Checks.nonNull(predicate, "filter predicate");
        Node<T> self = this;
        return new Node<T>(runtime) {
            private T held = initial;

            {
                runtime().registerReset(() -> held = initial);
            }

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
        return new Node<T>(runtime) {
            private T previous;
            private boolean first = true;

            {
                runtime().registerReset(() -> {
                    previous = null;
                    first = true;
                });
            }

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
     * Calls {@code consumer} during this node's runtime {@code tick()}
     * whenever this node's value changes. For writing to hardware:
     * motors, servos, LEDs. Subscriptions are cleared by the runtime's
     * {@code reset()} (end-of-run teardown); rebuild the graph afterward.
     */
    public Node<T> subscribe(Consumer<T> consumer) {
        subscribers.add(Objects.requireNonNull(consumer, "consumer"));
        runtime.registerSubscription(this);
        return this;
    }

    /**
     * Same as {@link #subscribe}: calls {@code consumer} during
     * {@code tick()} whenever the value changes. Reads better at call
     * sites that react to a value rather than drive hardware:
     * {@code speed.onChange(v -> telemetry.addData("speed", v))}.
     * Primitive nodes override it to keep their type for chaining.
     */
    public Node<T> onChange(Consumer<T> consumer) {
        subscribe(consumer);
        return this;
    }

    /** Accumulates state: output = accumulator(previous output, input). */
    public <R> Node<R> scan(R seed, BiFunction<R, T, R> accumulator) {
        Checks.nonNull(accumulator, "scan accumulator");
        Node<T> self = this;
        return new Node<R>(runtime) {
            private R state = seed;
            private long lastTick = -1;

            {
                runtime().registerReset(() -> {
                    state = seed;
                    lastTick = -1;
                });
            }

            @Override
            protected R compute() {
                long now = runtime().tickId();
                if (lastTick != now) {
                    lastTick = now;
                    state = accumulator.apply(state, self.get());
                }
                return state;
            }
        };
    }

    /** Follows {@code other} while {@code condition} is true, else this node. */
    public Node<T> switchTo(BooleanNode condition, Node<T> other) {
        Checks.nonNull(condition, "switchTo condition");
        Checks.nonNull(other, "switchTo other node");
        requireSameRuntime(condition);
        requireSameRuntime(other);
        Node<T> self = this;
        return new Node<T>(runtime) {
            @Override
            protected T compute() {
                return condition.getAsBoolean() ? other.get() : self.get();
            }
        };
    }

    /** Throws if {@code other} belongs to a different runtime than this node. */
    final void requireSameRuntime(Node<?> other) {
        Objects.requireNonNull(other, "other node");
        if (other.runtime != runtime) {
            throw new IllegalArgumentException(
                    "cannot combine dataflow nodes from different runtimes; "
                            + "build the whole graph on one IDataflowRuntime");
        }
    }

    void evaluateSubscription() {
        T current = get();
        if (!hasNotified || !Objects.equals(current, lastNotified)) {
            lastNotified = current;
            hasNotified = true;
            for (Consumer<T> subscriber : new ArrayList<>(subscribers)) {
                subscriber.accept(current);
            }
        }
    }

    /** Drops subscribers and notification state; called by runtime reset. */
    void clearSubscriptionState() {
        subscribers.clear();
        lastNotified = null;
        hasNotified = false;
    }
}
