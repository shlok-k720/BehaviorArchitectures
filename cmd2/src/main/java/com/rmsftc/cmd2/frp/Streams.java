package com.rmsftc.cmd2.frp;

import com.rmsftc.cmd2.command.Command;
import com.rmsftc.cmd2.frp.group.ParallelDeadlineStreamGroup;
import com.rmsftc.cmd2.frp.group.ParallelRaceStreamGroup;
import com.rmsftc.cmd2.frp.group.ParallelStreamGroup;
import com.rmsftc.cmd2.frp.group.SequentialStreamGroup;
import com.rmsftc.cmd2.requirements.Token;

import java.util.HashMap;
import java.util.Map;
import java.util.function.BiFunction;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/**
 * Entry points, factories, and the tick clock for FRP streams. cmd2 is
 * stream-oriented: everything you build is a stream; plain commands are
 * only the runtime underneath.
 */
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


    /** Runs {@code action} once, then finishes. */
    public static Stream<Boolean> runOnce(Runnable action, Token... requirements) {
        Stream<Boolean> command = Stream.lifecycle("RunOnce", action, () -> {
        }, () -> true, condition -> {
        });
        command.addRequirements(requirements);
        return command;
    }

    /** Runs {@code action} every tick, forever (until interrupted). */
    public static Stream<Boolean> run(Runnable action, Token... requirements) {
        Stream<Boolean> command = Stream.lifecycle("Run", () -> {
        }, action, () -> false, condition -> {
        });
        command.addRequirements(requirements);
        return command;
    }

    /** Runs {@code start} once, then idles until interrupted; {@code end} on stop. */
    public static Stream<Boolean> startEnd(Runnable start, Runnable end, Token... requirements) {
        Stream<Boolean> command = Stream.lifecycle("StartEnd", start, () -> {
        }, () -> false, condition -> end.run());
        command.addRequirements(requirements);
        return command;
    }

    /** Runs {@code action} every tick; {@code end} on stop. */
    public static Stream<Boolean> runEnd(Runnable action, Runnable end, Token... requirements) {
        Stream<Boolean> command = Stream.lifecycle("RunEnd", () -> {
        }, action, () -> false, condition -> end.run());
        command.addRequirements(requirements);
        return command;
    }

    public static Stream<Boolean> waitMs(long millis) {
        return new WaitStream(millis);
    }

    public static Stream<Boolean> waitUntil(BooleanSupplier condition) {
        return new WaitUntilStream(condition);
    }

    /** Does nothing and finishes immediately. */
    public static Stream<Boolean> none() {
        return runOnce(() -> {
        });
    }

    /** Does nothing and never finishes. */
    public static Stream<Boolean> idle(Token... requirements) {
        Stream<Boolean> command = Stream.lifecycle("Idle", () -> {
        }, () -> {
        }, () -> false, condition -> {
        });
        command.addRequirements(requirements);
        return command;
    }

    public static Stream<Boolean> print(String message) {
        return runOnce(() -> System.out.println(message));
    }

    public static Stream<Boolean> sequence(Command... commands) {
        return new SequentialStreamGroup(commands);
    }

    public static Stream<Boolean> parallel(Command... commands) {
        return new ParallelStreamGroup(commands);
    }

    public static Stream<Boolean> race(Command... commands) {
        return new ParallelRaceStreamGroup(commands);
    }

    public static Stream<Boolean> deadline(Command deadline, Command... others) {
        return new ParallelDeadlineStreamGroup(deadline, others);
    }

    /** Runs {@code onTrue} if the condition holds at initialize, else {@code onFalse}. */
    public static Stream<Boolean> either(Command onTrue, Command onFalse,
                                         BooleanSupplier condition) {
        Map<Boolean, Command> options = new HashMap<>();
        options.put(true, onTrue);
        options.put(false, onFalse);
        return new SelectStream<>(condition::getAsBoolean, options);
    }

    public static <K> Stream<Boolean> select(Supplier<K> selector, Map<K, Command> options) {
        return new SelectStream<>(selector, options);
    }

    /**
     * Builds the real command from the supplier when this command
     * initializes, then runs it. For decisions that depend on state at
     * start time, not build time.
     */
    public static Stream<Boolean> defer(Supplier<Command> supplier) {
        Command[] inner = new Command[1];
        return Stream.lifecycle("Defer",
                () -> {
                    inner[0] = supplier.get();
                    if (inner[0] != null) inner[0].initialize();
                },
                () -> {
                    if (inner[0] != null) inner[0].execute();
                },
                () -> inner[0] == null || inner[0].done(),
                condition -> {
                    if (inner[0] != null) inner[0].end(condition);
                });
    }

    /** Schedules the command directly and waits for it. See {@link ProxyStream}. */
    public static Stream<Boolean> proxy(Command command) {
        return new ProxyStream(command);
    }
}
