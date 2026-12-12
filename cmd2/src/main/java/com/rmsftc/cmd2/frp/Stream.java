package com.rmsftc.cmd2.frp;

import com.rmsftc.cmd2.command.Command;
import com.rmsftc.cmd2.command.CommandBase;
import com.rmsftc.cmd2.requirements.Token;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BiFunction;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;
import com.rmsftc.cmd2.behavior.EndCondition;
import java.util.ArrayDeque;
import java.util.function.BooleanSupplier;

/**
 * A stream of values over time — and a command. FRP is cmd2's main way of
 * making commands: you build a stream graph, schedule it like any command,
 * and the scheduler ticks it. There is no conversion step.
 *
 * <pre>
 * Stream&lt;Boolean&gt; atSpeed = Streams.source(shooter::getVelocity)
 *         .map(v -&gt; Math.abs(v - target) &lt; 50)
 *         .debounce(100)
 *         .distinctUntilChanged();
 * atSpeed.requiring(shooter).schedule();
 * </pre>
 *
 * Evaluation is pull-based and memoized per scheduler tick, like the
 * dataflow module: reading a stream computes it and its dependencies at
 * most once per tick. A stream command finishes when its completion
 * condition holds (see {@link #until} / {@link #take}); a plain stream
 * runs until interrupted, which is what you want for wiring like
 * "feeder power follows atSpeed and trigger".
 */
public abstract class Stream<T> extends CommandBase {
    private long computedAtTick = -1;
    private T value;
    private final List<Consumer<T>> subscribers = new ArrayList<>();
    private T lastNotified;
    private boolean hasNotified;
    private Predicate<T> completion;

    protected Stream(String name) {
        super(name);
    }

    protected abstract T compute();

    /**
     * Builds a stream from lifecycle pieces — the bridge for code that
     * thinks in initialize/loop/done/end. The stream's value is its
     * done state.
     */
    public static Stream<Boolean> lifecycle(String name, Runnable initialize,
                                            Runnable loop,
                                            BooleanSupplier done,
                                            Consumer<EndCondition> end) {
        return new Stream<Boolean>(name) {
            @Override
            public void initialize() {
                initialize.run();
            }

            @Override
            protected Boolean compute() {
                loop.run();
                return done.getAsBoolean();
            }

            @Override
            public boolean done() {
                return get();
            }

            @Override
            public void end(EndCondition condition) {
                end.accept(condition);
            }
        };
    }

    /** Current value, computed (with dependencies) at most once per tick. */
    public final T get() {
        long now = Streams.tickId();
        if (computedAtTick != now) {
            value = compute();
            computedAtTick = now;
            notifySubscribers(value);
        }
        return value;
    }

    /** Declares the tokens this stream needs while scheduled. Returns this. */
    public Stream<T> requiring(Token... tokens) {
        addRequirements(tokens);
        return this;
    }

    /** Finishes the stream command when the predicate holds for its value. */
    public Stream<T> until(Predicate<T> predicate) {
        this.completion = predicate;
        return this;
    }

    @Override
    protected void loop() {
        get();
    }

    private void notifySubscribers(T current) {
        if (!hasNotified || !Objects.equals(current, lastNotified)) {
            lastNotified = current;
            hasNotified = true;
            for (Consumer<T> subscriber : subscribers) {
                subscriber.accept(current);
            }
        }
    }

    @Override
    public boolean done() {
        return completion != null && completion.test(get());
    }

    /** Calls {@code consumer} each tick the value changes, while scheduled. */
    public Stream<T> subscribe(Consumer<T> consumer) {
        subscribers.add(consumer);
        return this;
    }

    /**
     * Schedules {@code command} each time the value changes, while this
     * stream is scheduled. The command is scheduled as-is, so use a fresh
     * instance per change via {@link #subscribe(Supplier)} if it can run
     * more than once. For "run while true", use a Trigger on this stream.
     */
    public Stream<T> subscribe(Command command) {
        return subscribe(value -> command.schedule());
    }

    /**
     * Schedules a fresh command from {@code factory} each time the value
     * changes, while this stream is scheduled.
     */
    public Stream<T> subscribe(Supplier<? extends Command> factory) {
        return subscribe(value -> factory.get().schedule());
    }

    // Operators. Each returns a new stream carrying this stream's
    // requirements; the source stream is composed into it and must not be
    // scheduled separately.

    private <R> Stream<R> derived(String name, Supplier<R> compute) {
        Stream<R> result = Streams.derived(name, compute);
        result.addRequirements(getRequirements().toArray(new Token[0]));
        return result;
    }

    public <R> Stream<R> map(Function<T, R> function) {
        Stream<T> self = this;
        return derived("map", () -> function.apply(self.get()));
    }

    /** Holds the last value passing the filter; initial until one does. */
    public Stream<T> filter(Predicate<T> predicate, T initial) {
        Stream<T> self = this;
        return derived("filter", new Supplier<T>() {
            private T held = initial;

            @Override
            public T get() {
                T current = self.get();
                if (predicate.test(current)) held = current;
                return held;
            }
        });
    }

    /** Maps each value to a stream and follows the newest one (switchMap). */
    public <R> Stream<R> flatMap(Function<T, Stream<R>> function) {
        Stream<T> self = this;
        return derived("flatMap", new Supplier<R>() {
            private T lastInput;
            private Stream<R> inner;
            private boolean first = true;

            @Override
            public R get() {
                T current = self.get();
                if (first || !Objects.equals(current, lastInput)) {
                    lastInput = current;
                    inner = function.apply(current);
                    first = false;
                }
                return inner.get();
            }
        });
    }

    public Stream<T> distinctUntilChanged() {
        Stream<T> self = this;
        return derived("distinctUntilChanged", new Supplier<T>() {
            private T previous;
            private boolean first = true;

            @Override
            public T get() {
                T current = self.get();
                if (first || !Objects.equals(current, previous)) {
                    previous = current;
                    first = false;
                }
                return previous;
            }
        });
    }

    /** Accumulates state: output = accumulator(previous output, input). */
    public <R> Stream<R> scan(R seed, BiFunction<R, T, R> accumulator) {
        Stream<T> self = this;
        return derived("scan", new Supplier<R>() {
            private R state = seed;
            private long lastTick = -1;

            @Override
            public R get() {
                long now = Streams.tickId();
                if (lastTick != now) {
                    lastTick = now;
                    state = accumulator.apply(state, self.get());
                }
                return state;
            }
        });
    }

    /** Side effect on each new value, value passes through. */
    public Stream<T> peek(Consumer<T> action) {
        Stream<T> self = this;
        return derived("peek", new Supplier<T>() {
            private T previous;
            private boolean first = true;

            @Override
            public T get() {
                T current = self.get();
                if (first || !Objects.equals(current, previous)) {
                    previous = current;
                    first = false;
                    action.accept(current);
                }
                return current;
            }
        });
    }

    /** Emits {@code initial} first, then follows this stream. */
    public Stream<T> startWith(T initial) {
        Stream<T> self = this;
        return derived("startWith", new Supplier<T>() {
            private boolean first = true;

            @Override
            public T get() {
                if (first) {
                    first = false;
                    return initial;
                }
                return self.get();
            }
        });
    }

    /** Finishes after {@code count} ticks. */
    public Stream<T> take(long count) {
        long[] seen = {0};
        return until(v -> ++seen[0] >= count);
    }

    /** Skips the first {@code count} ticks, holding {@code initial}. */
    public Stream<T> skip(long count, T initial) {
        Stream<T> self = this;
        return derived("skip", new Supplier<T>() {
            private long seen = 0;

            @Override
            public T get() {
                seen++;
                return seen <= count ? initial : self.get();
            }
        });
    }

    /** True only after the value has held for {@code millis} (boolean streams). */
    public Stream<T> debounce(long millis) {
        Stream<T> self = this;
        return derived("debounce", new Supplier<T>() {
            private T candidate;
            private T emitted;
            private long since = -1;
            private boolean first = true;

            @Override
            public T get() {
                T current = self.get();
                long now = System.currentTimeMillis();
                if (first) {
                    first = false;
                    candidate = current;
                    emitted = current;
                    since = now;
                    return emitted;
                }
                if (!Objects.equals(current, candidate)) {
                    candidate = current;
                    since = now;
                }
                if (now - since >= millis) {
                    emitted = candidate;
                }
                return emitted;
            }
        });
    }

    /** At most one new value per {@code millis}; holds between emissions. */
    public Stream<T> throttle(long millis) {
        Stream<T> self = this;
        return derived("throttle", new Supplier<T>() {
            private T emitted;
            private long lastEmit = -1;

            @Override
            public T get() {
                long now = System.currentTimeMillis();
                if (lastEmit < 0 || now - lastEmit >= millis) {
                    emitted = self.get();
                    lastEmit = now;
                }
                return emitted;
            }
        });
    }

    /** Delays values by {@code millis}. */
    public Stream<T> delay(long millis) {
        Stream<T> self = this;
        return derived("delay", new Supplier<T>() {
            private final ArrayDeque<Object[]> queue = new ArrayDeque<>();
            private T emitted;

            @Override
            public T get() {
                long now = System.currentTimeMillis();
                queue.add(new Object[]{now + millis, self.get()});
                while (!queue.isEmpty() && (Long) queue.peek()[0] <= now) {
                    @SuppressWarnings("unchecked")
                    T next = (T) queue.poll()[1];
                    emitted = next;
                }
                return emitted;
            }
        });
    }

    // Terminal-style queries as streams (Java Stream parity).

    public Stream<Long> count() {
        return scan(0L, (state, v) -> state + 1);
    }

    public Stream<Boolean> anyMatch(Predicate<T> predicate) {
        return scan(false, (state, v) -> state || predicate.test(v));
    }

    public Stream<Boolean> allMatch(Predicate<T> predicate) {
        return scan(true, (state, v) -> state && predicate.test(v));
    }

    public Stream<Boolean> noneMatch(Predicate<T> predicate) {
        return anyMatch(predicate).map(b -> !b);
    }

    public Stream<Optional<T>> findFirst(Predicate<T> predicate) {
        return scan(Optional.empty(), (state, v) ->
                state.isPresent() ? state : (predicate.test(v) ? Optional.of(v) : state));
    }

    public Stream<Optional<T>> min(Comparator<T> comparator) {
        return scan(Optional.empty(), (state, v) ->
                !state.isPresent() || comparator.compare(v, state.get()) < 0
                        ? Optional.of(v) : state);
    }

    public Stream<Optional<T>> max(Comparator<T> comparator) {
        return min(comparator.reversed());
    }

    /** Collects every value into a list (grows forever — use for logging). */
    public Stream<List<T>> collect() {
        return scan(new ArrayList<>(), (state, v) -> {
            state.add(v);
            return state;
        });
    }
}
