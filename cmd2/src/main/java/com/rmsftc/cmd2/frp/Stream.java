package com.rmsftc.cmd2.frp;

import com.rmsftc.cmd2.behavior.EndCondition;
import com.rmsftc.cmd2.command.Command;
import com.rmsftc.cmd2.command.CommandBase;
import com.rmsftc.cmd2.requirements.Token;
import com.rmsftc.cmd2.validation.Validate;

import java.util.ArrayDeque;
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
 *
 * <p><b>Configure before composing.</b> Operators, groups, and decorators
 * snapshot a stream's requirements and scheduling metadata (priority,
 * interruption/conflict/blocked behavior) at composition time. Calling
 * {@link #requiring} or a {@code withX} method on the source afterwards
 * does not change the composed stream — configure the source first, or
 * configure the composed result before scheduling it.
 *
 * <p>Subclasses that override {@link #initialize} or {@link #resume}
 * must call the {@code super} method so the per-tick value cache resets.
 */
public abstract class Stream<T> extends CommandBase<Stream<T>> {
    private long computedAtTick = -1;
    private T value;
    private final List<Consumer<T>> subscribers = new ArrayList<>();
    private T lastNotified;
    private boolean hasNotified;
    private Predicate<T> completion;
    private boolean completionMet;

    protected Stream(String name) {
        super(name);
    }

    protected abstract T compute();

    /**
     * Sets the completion condition evaluated once per tick, right after
     * {@link #compute}. For boolean streams whose value is their done
     * state: {@code completeWhen(v -> v)}.
     */
    protected final void completeWhen(Predicate<T> completion) {
        this.completion = Validate.notNull(completion, "completeWhen completion");
    }

    /**
     * Builds a stream from lifecycle pieces — the bridge for code that
     * thinks in initialize/loop/done/end. The stream's value is its
     * done state.
     */
    public static Stream<Boolean> lifecycle(String name, Runnable initialize,
                                            Runnable loop,
                                            BooleanSupplier done,
                                            Consumer<EndCondition> end) {
        return lifecycle(name, initialize, loop, done, end, () -> {
        });
    }

    /** Like {@link #lifecycle(String, Runnable, Runnable, BooleanSupplier, Consumer)}, with a resume hook. */
    public static Stream<Boolean> lifecycle(String name, Runnable initialize,
                                            Runnable loop,
                                            BooleanSupplier done,
                                            Consumer<EndCondition> end,
                                            Runnable resume) {
        Validate.name(name, "Stream.lifecycle name");
        Validate.notNull(initialize, "Stream.lifecycle initialize");
        Validate.notNull(loop, "Stream.lifecycle loop");
        Validate.notNull(done, "Stream.lifecycle done");
        Validate.notNull(end, "Stream.lifecycle end");
        Validate.notNull(resume, "Stream.lifecycle resume");
        return new Stream<Boolean>(name) {
            {
                completeWhen(v -> v);
            }

            @Override
            public void initialize() {
                super.initialize();
                initialize.run();
            }

            @Override
            public void resume() {
                super.resume();
                resume.run();
            }

            @Override
            protected Boolean compute() {
                loop.run();
                return done.getAsBoolean();
            }

            @Override
            public void end(EndCondition condition) {
                end.accept(condition);
            }
        };
    }

    @Override
    public void initialize() {
        computedAtTick = -1;
        completionMet = false;
        hasNotified = false;
    }

    @Override
    public void resume() {
        computedAtTick = -1;
        completionMet = false;
        hasNotified = false;
    }

    /** Current value, computed (with dependencies) at most once per tick. */
    public final T get() {
        long now = Streams.tickId();
        if (computedAtTick != now) {
            value = compute();
            computedAtTick = now;
            // Completion is decided here, once per tick, alongside the
            // value — done() only reports the cached result, so neither
            // the predicate nor compute() is polled a second time.
            completionMet = completion != null && completion.test(value);
            notifySubscribers(value);
        }
        return value;
    }

    // requiring(...) is inherited from CommandBase and returns
    // Stream<T> (the self type), so chains keep the stream type:
    // Streams.run(action).requiring(shooter).withName("x") is still a
    // Stream<Boolean>. Call it before composing this stream into an
    // operator/group, or on the composed result: composition snapshots
    // requirements.

    /**
     * A derived stream that finishes when the predicate holds for this
     * stream's value. This stream is not mutated and can still be used
     * (or scheduled) on its own; the derived stream snapshots this
     * stream's requirements and scheduling metadata.
     */
    public Stream<T> until(Predicate<T> predicate) {
        Validate.notNull(predicate, "until predicate");
        Stream<T> self = this;
        Stream<T> result = derived("until", self::get);
        result.completion = v -> predicate.test(v) || self.completionMet;
        return result;
    }

    // No untilTrue(Predicate) alias here on purpose: on a
    // Stream<Boolean> it would make Kotlin's untilTrue { condition }
    // ambiguous between Predicate<Boolean> and BooleanSupplier.
    // untilTrue(BooleanSupplier) is inherited from CommandBase; the
    // predicate form stays until { value -> ... }.

    @Override
    protected void loop() {
        get();
    }

    private void notifySubscribers(T current) {
        if (!hasNotified || !Objects.equals(current, lastNotified)) {
            lastNotified = current;
            hasNotified = true;
            for (Consumer<T> subscriber : new ArrayList<>(subscribers)) {
                subscriber.accept(current);
            }
        }
    }

    /**
     * Whether the completion condition held at the last computation.
     * Computes the value first if this tick has not computed it yet;
     * after {@code execute()} in the same tick this is a cached read.
     */
    @Override
    public boolean done() {
        if (computedAtTick != Streams.tickId()) {
            get();
        }
        return completionMet;
    }

    /** Calls {@code consumer} each tick the value changes, while scheduled. */
    public Stream<T> subscribe(Consumer<T> consumer) {
        subscribers.add(Validate.notNull(consumer, "subscribe consumer"));
        return this;
    }

    /**
     * Schedules {@code command} each time the value changes, while this
     * stream is scheduled. The command is scheduled as-is, so use a fresh
     * instance per change via {@link #subscribe(Supplier)} if it can run
     * more than once. For "run while true", use a Trigger on this stream.
     */
    public Stream<T> subscribe(Command command) {
        Validate.notNull(command, "subscribe command");
        return subscribe(value -> command.schedule());
    }

    /**
     * Schedules a fresh command from {@code factory} each time the value
     * changes, while this stream is scheduled.
     */
    public Stream<T> subscribe(Supplier<? extends Command> factory) {
        Validate.notNull(factory, "subscribe factory");
        return subscribe(value -> {
            Command command = factory.get();
            if (command == null) {
                throw new IllegalStateException(
                        "subscribe factory returned null; return a fresh command"
                                + " from the factory on every value change");
            }
            command.schedule();
        });
    }

    // Operators. Each returns a new stream snapshot-carrying this stream's
    // requirements and scheduling metadata; configure this stream before
    // composing it. The source is pulled by the derived stream and should
    // not also be scheduled separately (both would claim the same tokens).

    private <R> Stream<R> derived(String name, Supplier<R> compute) {
        Stream<T> self = this;
        Stream<R> result = Streams.derived(name, compute);
        result.addRequirements(getRequirements().toArray(new Token[0]));
        result.withPriority(priority().getValue());
        result.withInterruptionBehavior(getInterruptionBehavior());
        result.withConflictBehavior(getConflictBehavior());
        result.withBlockedBehavior(getBlockedBehavior());
        if (completion != null) {
            // Completion carries through operators: if the source stream
            // finishes, the derived stream finishes with it.
            result.completion = v -> self.completionMet;
        }
        return result;
    }

    public <R> Stream<R> map(Function<T, R> function) {
        Validate.notNull(function, "map function");
        Stream<T> self = this;
        return derived("map", () -> function.apply(self.get()));
    }

    /** Holds the last value passing the filter; initial until one does. */
    public Stream<T> filter(Predicate<T> predicate, T initial) {
        Validate.notNull(predicate, "filter predicate");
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
        Validate.notNull(function, "flatMap function");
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
        Validate.notNull(accumulator, "scan accumulator");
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
        Validate.notNull(action, "peek action");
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

    /**
     * A derived stream that finishes after {@code count} ticks of being
     * pulled (a count of 0 finishes on the first tick; a negative count
     * is rejected when the stream is built). This stream is not mutated.
     * The count advances in compute, once per tick, not in a completion
     * predicate.
     */
    public Stream<T> take(long count) {
        Validate.count(count, "take count");
        Stream<T> self = this;
        long[] seen = {0};
        Stream<T> result = derived("take", () -> {
            seen[0]++;
            return self.get();
        });
        result.completion = v -> seen[0] >= count || self.completionMet;
        return result;
    }

    /** Skips the first {@code count} ticks, holding {@code initial}. */
    public Stream<T> skip(long count, T initial) {
        Validate.count(count, "skip count");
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

    /** Emits a value only after it has held for {@code millis}. */
    public Stream<T> debounce(long millis) {
        Validate.durationMs(millis, "debounce millis");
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
        Validate.durationMs(millis, "throttle millis");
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
        Validate.durationMs(millis, "delay millis");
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
        Validate.notNull(predicate, "anyMatch predicate");
        return scan(false, (state, v) -> state || predicate.test(v));
    }

    public Stream<Boolean> allMatch(Predicate<T> predicate) {
        Validate.notNull(predicate, "allMatch predicate");
        return scan(true, (state, v) -> state && predicate.test(v));
    }

    public Stream<Boolean> noneMatch(Predicate<T> predicate) {
        Validate.notNull(predicate, "noneMatch predicate");
        return anyMatch(predicate).map(b -> !b);
    }

    public Stream<Optional<T>> findFirst(Predicate<T> predicate) {
        Validate.notNull(predicate, "findFirst predicate");
        return scan(Optional.empty(), (state, v) ->
                state.isPresent() ? state : (predicate.test(v) ? Optional.of(v) : state));
    }

    public Stream<Optional<T>> min(Comparator<T> comparator) {
        Validate.notNull(comparator, "min comparator");
        return scan(Optional.empty(), (state, v) ->
                !state.isPresent() || comparator.compare(v, state.get()) < 0
                        ? Optional.of(v) : state);
    }

    public Stream<Optional<T>> max(Comparator<T> comparator) {
        Validate.notNull(comparator, "max comparator");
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
