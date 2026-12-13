package com.rmsftc.cmd2.frp;

import com.rmsftc.cmd2.behavior.EndCondition;
import com.rmsftc.cmd2.command.Command;
import com.rmsftc.cmd2.frp.decorators.CallbackStream;
import com.rmsftc.cmd2.frp.decorators.PerpetualStream;
import com.rmsftc.cmd2.frp.decorators.RepeatStream;
import com.rmsftc.cmd2.frp.decorators.RetryStream;
import com.rmsftc.cmd2.frp.forking.AwaitStream;
import com.rmsftc.cmd2.frp.forking.ScheduleStream;
import com.rmsftc.cmd2.frp.group.ParallelDeadlineStreamGroup;
import com.rmsftc.cmd2.frp.group.ParallelRaceStreamGroup;
import com.rmsftc.cmd2.frp.group.ParallelStreamGroup;
import com.rmsftc.cmd2.frp.group.SequentialStreamGroup;
import com.rmsftc.cmd2.frp.selectors.ConditionalStream;
import com.rmsftc.cmd2.frp.selectors.DeferredStream;
import com.rmsftc.cmd2.requirements.Token;

import java.util.HashMap;
import java.util.Map;
import java.util.function.BiFunction;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Entry points, factories, and the tick clock for FRP streams. cmd2 is
 * stream-oriented: everything you build is a stream; plain commands are
 * only the runtime underneath.
 *
 * <p><b>Configure before composing.</b> Groups, decorators, selectors,
 * and derived streams snapshot their children's requirements at
 * composition time. Add requirements to a child before composing it, or
 * to the composed result before scheduling; later changes to the child
 * do not propagate.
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

    /**
     * Latest value of each stream, combined. The result claims both
     * streams' requirements (snapshot at composition — configure the
     * inputs first).
     */
    public static <A, B, R> Stream<R> combineLatest(Stream<A> a, Stream<B> b,
                                                    BiFunction<A, B, R> function) {
        Stream<R> result = derived("combineLatest", () -> function.apply(a.get(), b.get()));
        result.addRequirements(a.getRequirements().toArray(new Token[0]));
        result.addRequirements(b.getRequirements().toArray(new Token[0]));
        return result;
    }

    /**
     * Follows {@code first} until {@code switchWhen} is true, then
     * {@code second}. The result claims all three streams' requirements
     * (snapshot at composition — configure the inputs first).
     */
    public static <T> Stream<T> concat(Stream<T> first, Stream<Boolean> switchWhen,
                                       Stream<T> second) {
        Stream<T> result = derived("concat",
                () -> switchWhen.get() ? second.get() : first.get());
        result.addRequirements(first.getRequirements().toArray(new Token[0]));
        result.addRequirements(switchWhen.getRequirements().toArray(new Token[0]));
        result.addRequirements(second.getRequirements().toArray(new Token[0]));
        return result;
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

    /**
     * Runs {@code start} once, then idles until interrupted; {@code end}
     * runs when it stops, including a suspend (it does not run again on
     * resume, and {@code start} does not re-run).
     */
    public static Stream<Boolean> startEnd(Runnable start, Runnable end, Token... requirements) {
        Stream<Boolean> command = Stream.lifecycle("StartEnd", start, () -> {
        }, () -> false, condition -> end.run());
        command.addRequirements(requirements);
        return command;
    }

    /** Runs {@code action} every tick; {@code end} runs when it stops, including a suspend. */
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
     * start time, not build time. The built command's requirements are
     * not claimed by this stream (they are unknown until initialize, after
     * the scheduler has already resolved conflicts) — declare them on the
     * result with {@code requiring(...)} if they matter.
     */
    public static Stream<Boolean> defer(Supplier<Command> supplier) {
        Command[] inner = new Command[1];
        boolean[] innerDone = {false};
        boolean[] suspended = {false};
        return Stream.lifecycle("Defer",
                () -> {
                    suspended[0] = false;
                    innerDone[0] = false;
                    inner[0] = supplier.get();
                    if (inner[0] != null) inner[0].initialize();
                },
                () -> innerDone[0] = inner[0] == null || inner[0].execute(),
                () -> innerDone[0],
                condition -> {
                    if (inner[0] == null) return;
                    if (suspended[0] && condition != EndCondition.SUSPENDED) {
                        suspended[0] = false;
                        return;
                    }
                    suspended[0] = condition == EndCondition.SUSPENDED;
                    inner[0].end(condition);
                },
                () -> {
                    if (suspended[0]) {
                        suspended[0] = false;
                        if (inner[0] != null) inner[0].resume();
                    }
                });
    }

    /** Schedules the command directly and waits for it. See {@link ProxyStream}. */
    public static Stream<Boolean> proxy(Command command) {
        return new ProxyStream(command);
    }

    // ---- decorators / selectors / forking (cmd1, WPILib, SolversLib, Ivy) ----

    public static Stream<Boolean> retry(Supplier<Command> factory,
                                        BooleanSupplier success, int maxRetries) {
        return new RetryStream(factory, success, maxRetries);
    }

    public static Stream<Boolean> perpetual(Command command) {
        return new PerpetualStream(command);
    }

    public static Stream<Boolean> repeat(Supplier<Command> factory, int times) {
        return new RepeatStream(factory, times);
    }

    public static Stream<Boolean> repeatUntil(Supplier<Command> factory,
                                              BooleanSupplier until) {
        return new RepeatStream(factory, until);
    }

    public static Stream<Boolean> callback(Command command,
                                           Consumer<EndCondition> callback) {
        return new CallbackStream(command, callback);
    }

    public static Stream<Boolean> conditional(Command onTrue, Command onFalse,
                                              BooleanSupplier condition) {
        return new ConditionalStream(onTrue, onFalse, condition);
    }

    public static Stream<Boolean> deferred(Supplier<Command> supplier) {
        return new DeferredStream(supplier);
    }

    public static Stream<Boolean> schedule(Command command) {
        return new ScheduleStream(command);
    }

    public static Stream<Boolean> await(Command command) {
        return new AwaitStream(command);
    }

    /** Runs {@code action} on a daemon thread after a delay, then finishes. */
    public static Stream<Boolean> notifier(long delayMs, Runnable action) {
        return Stream.lifecycle("Notifier",
                () -> {
                    Thread thread = new Thread(() -> {
                        try {
                            Thread.sleep(delayMs);
                        } catch (InterruptedException ignored) {
                        }
                        action.run();
                    });
                    thread.setDaemon(true);
                    thread.start();
                },
                () -> {
                },
                () -> true,
                condition -> {
                });
    }
}
