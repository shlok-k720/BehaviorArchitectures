package com.rmsftc.cmd2.frp;

import com.rmsftc.utils.logger.Logger;
import com.rmsftc.cmd2.logging.LogType;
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
import com.rmsftc.cmd2.validation.Validate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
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
        Validate.notNull(supplier, "Streams.source supplier");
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
        Validate.notNull(a, "Streams.combineLatest a");
        Validate.notNull(b, "Streams.combineLatest b");
        Validate.notNull(function, "Streams.combineLatest function");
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
        Validate.notNull(first, "Streams.concat first");
        Validate.notNull(switchWhen, "Streams.concat switchWhen");
        Validate.notNull(second, "Streams.concat second");
        Stream<T> result = derived("concat",
                () -> switchWhen.get() ? second.get() : first.get());
        result.addRequirements(first.getRequirements().toArray(new Token[0]));
        result.addRequirements(switchWhen.getRequirements().toArray(new Token[0]));
        result.addRequirements(second.getRequirements().toArray(new Token[0]));
        return result;
    }


    // ---- boolean combinators -------------------------------------
    // Value streams: the result's value is the combination, recomputed
    // each tick from the inputs. They never finish on their own (like
    // source(...)); end them with untilTrue(...)/withTimeout(...) or by
    // cancelling. Requirements are the union of the inputs', snapshot
    // at composition — configure inputs first.

    /** True when every input is true. {@code and()} with no inputs is true. */
    @SafeVarargs
    public static Stream<Boolean> and(Stream<Boolean>... inputs) {
        Validate.noNulls(inputs, "Streams.and inputs");
        return and(Arrays.asList(inputs));
    }

    /** List form of {@link #and(Stream[])}. */
    public static Stream<Boolean> and(List<? extends Stream<Boolean>> inputs) {
        List<Stream<Boolean>> copy = booleanInputs(inputs, "Streams.and inputs");
        return booleanCombination("and", copy, values -> {
            for (boolean value : values) {
                if (!value) return false;
            }
            return true;
        });
    }

    /** True when any input is true. {@code or()} with no inputs is false. */
    @SafeVarargs
    public static Stream<Boolean> or(Stream<Boolean>... inputs) {
        Validate.noNulls(inputs, "Streams.or inputs");
        return or(Arrays.asList(inputs));
    }

    /** List form of {@link #or(Stream[])}. */
    public static Stream<Boolean> or(List<? extends Stream<Boolean>> inputs) {
        List<Stream<Boolean>> copy = booleanInputs(inputs, "Streams.or inputs");
        return booleanCombination("or", copy, values -> {
            for (boolean value : values) {
                if (value) return true;
            }
            return false;
        });
    }

    /**
     * True when an odd number of inputs are true. With two inputs this
     * is the usual exclusive-or: exactly one of them.
     */
    @SafeVarargs
    public static Stream<Boolean> xor(Stream<Boolean>... inputs) {
        Validate.noNulls(inputs, "Streams.xor inputs");
        return xor(Arrays.asList(inputs));
    }

    /** List form of {@link #xor(Stream[])}. */
    public static Stream<Boolean> xor(List<? extends Stream<Boolean>> inputs) {
        List<Stream<Boolean>> copy = booleanInputs(inputs, "Streams.xor inputs");
        return booleanCombination("xor", copy, values -> {
            boolean result = false;
            for (boolean value : values) {
                result ^= value;
            }
            return result;
        });
    }

    /** The opposite of {@code input}, each tick. */
    public static Stream<Boolean> not(Stream<Boolean> input) {
        Validate.notNull(input, "Streams.not input");
        Stream<Boolean> result = derived("not", () -> !Boolean.TRUE.equals(input.get()));
        result.addRequirements(input.getRequirements().toArray(new Token[0]));
        return result;
    }

    private interface BooleanCombination {
        boolean combine(boolean[] values);
    }

    private static List<Stream<Boolean>> booleanInputs(
            List<? extends Stream<Boolean>> inputs, String what) {
        Validate.noNulls(inputs, what);
        return new ArrayList<>(inputs);
    }

    private static Stream<Boolean> booleanCombination(
            String name, List<Stream<Boolean>> inputs, BooleanCombination combination) {
        Stream<Boolean> result = derived(name, () -> {
            boolean[] values = new boolean[inputs.size()];
            for (int i = 0; i < inputs.size(); i++) {
                // A null value from a boolean stream counts as false,
                // rather than crashing the tick with an unboxing NPE.
                values[i] = Boolean.TRUE.equals(inputs.get(i).get());
            }
            return combination.combine(values);
        });
        for (Stream<Boolean> input : inputs) {
            result.addRequirements(input.getRequirements().toArray(new Token[0]));
        }
        return result;
    }

    /** Runs {@code action} once, then finishes. */
    public static Stream<Boolean> runOnce(Runnable action, Token... requirements) {
        Validate.notNull(action, "Streams.runOnce action");
        Validate.noNulls(requirements, "Streams.runOnce requirements");
        Stream<Boolean> command = Stream.lifecycle("RunOnce", action, () -> {
        }, () -> true, condition -> {
        });
        command.addRequirements(requirements);
        return command;
    }

    /** Runs {@code action} every tick, forever (until interrupted). */
    public static Stream<Boolean> run(Runnable action, Token... requirements) {
        Validate.notNull(action, "Streams.run action");
        Validate.noNulls(requirements, "Streams.run requirements");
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
        Validate.notNull(start, "Streams.startEnd start");
        Validate.notNull(end, "Streams.startEnd end");
        Validate.noNulls(requirements, "Streams.startEnd requirements");
        Stream<Boolean> command = Stream.lifecycle("StartEnd", start, () -> {
        }, () -> false, condition -> end.run());
        command.addRequirements(requirements);
        return command;
    }

    /** Runs {@code action} every tick; {@code end} runs when it stops, including a suspend. */
    public static Stream<Boolean> runEnd(Runnable action, Runnable end, Token... requirements) {
        Validate.notNull(action, "Streams.runEnd action");
        Validate.notNull(end, "Streams.runEnd end");
        Validate.noNulls(requirements, "Streams.runEnd requirements");
        Stream<Boolean> command = Stream.lifecycle("RunEnd", () -> {
        }, action, () -> false, condition -> end.run());
        command.addRequirements(requirements);
        return command;
    }

    /**
     * Runs {@code action} every tick until {@code done} becomes true,
     * then finishes. The condition is checked after the action each
     * tick, so the action runs at least once. For "run until the
     * shooter is at speed":
     *
     * <pre>
     * Streams.runUntil(shooter::spinUp, shooter::atSpeed, shooter)
     * </pre>
     */
    public static Stream<Boolean> runUntil(Runnable action, BooleanSupplier done,
                                           Token... requirements) {
        Validate.notNull(action, "Streams.runUntil action");
        Validate.notNull(done, "Streams.runUntil done");
        Validate.noNulls(requirements, "Streams.runUntil requirements");
        Stream<Boolean> command = Stream.lifecycle("RunUntil", () -> {
        }, action, done, condition -> {
        });
        command.addRequirements(requirements);
        return command;
    }

    /**
     * Runs {@code action} every tick for {@code millis} milliseconds,
     * then finishes. {@code runFor(action, 0)} runs the action once.
     */
    public static Stream<Boolean> runFor(Runnable action, long millis,
                                         Token... requirements) {
        Validate.notNull(action, "Streams.runFor action");
        Validate.durationMs(millis, "Streams.runFor millis");
        Validate.noNulls(requirements, "Streams.runFor requirements");
        long[] startMs = {0};
        Stream<Boolean> command = Stream.lifecycle("RunFor(" + millis + "ms)",
                () -> startMs[0] = System.currentTimeMillis(),
                action,
                () -> System.currentTimeMillis() - startMs[0] >= millis,
                condition -> {
                });
        command.addRequirements(requirements);
        return command;
    }

    /** Seconds form of {@link #runFor(Runnable, long, Token...)}. */
    public static Stream<Boolean> runForSeconds(Runnable action, double seconds,
                                                Token... requirements) {
        return runFor(action,
                Validate.secondsToMs(seconds, "Streams.runForSeconds seconds"),
                requirements);
    }

    public static Stream<Boolean> waitMs(long millis) {
        Validate.durationMs(millis, "Streams.waitMs millis");
        return new WaitStream(millis);
    }

    /** Waits {@code seconds} seconds: {@code Streams.waitSeconds(0.5)}. */
    public static Stream<Boolean> waitSeconds(double seconds) {
        return new WaitStream(Validate.secondsToMs(seconds, "Streams.waitSeconds seconds"));
    }

    public static Stream<Boolean> waitUntil(BooleanSupplier condition) {
        Validate.notNull(condition, "Streams.waitUntil condition");
        return new WaitUntilStream(condition);
    }

    /** Does nothing and finishes immediately. */
    public static Stream<Boolean> none() {
        return runOnce(() -> {
        });
    }

    /** Does nothing and never finishes. */
    public static Stream<Boolean> idle(Token... requirements) {
        Validate.noNulls(requirements, "Streams.idle requirements");
        Stream<Boolean> command = Stream.lifecycle("Idle", () -> {
        }, () -> {
        }, () -> false, condition -> {
        });
        command.addRequirements(requirements);
        return command;
    }

    /**
     * Prints {@code message} once, to standard output and to the cmd2
     * log (INFO, caption {@code "cmd2"}), then finishes. The log copy is
     * what reaches telemetry when logging is wired; see
     * {@code com.rmsftc.cmd2.logging.LogType}.
     */
    public static Stream<Boolean> print(String message) {
        Validate.notNull(message, "Streams.print message");
        return runOnce(() -> {
            System.out.println(message);
            Logger.info(LogType.CMD2, "cmd2", message);
        });
    }

    public static Stream<Boolean> sequence(Command... commands) {
        return new SequentialStreamGroup(commands);
    }

    /** List form: {@code Streams.sequence(stepList)} — no {@code toArray}. */
    public static Stream<Boolean> sequence(List<? extends Command> commands) {
        return new SequentialStreamGroup(commands);
    }

    public static Stream<Boolean> parallel(Command... commands) {
        return new ParallelStreamGroup(commands);
    }

    /** List form: {@code Streams.parallel(stepList)} — no {@code toArray}. */
    public static Stream<Boolean> parallel(List<? extends Command> commands) {
        return new ParallelStreamGroup(commands);
    }

    public static Stream<Boolean> race(Command... commands) {
        return new ParallelRaceStreamGroup(commands);
    }

    /** List form: {@code Streams.race(stepList)} — no {@code toArray}. */
    public static Stream<Boolean> race(List<? extends Command> commands) {
        return new ParallelRaceStreamGroup(commands);
    }

    public static Stream<Boolean> deadline(Command deadline, Command... others) {
        return new ParallelDeadlineStreamGroup(deadline, others);
    }

    /** List form: {@code Streams.deadline(deadline, otherList)}. */
    public static Stream<Boolean> deadline(Command deadline,
                                           List<? extends Command> others) {
        return new ParallelDeadlineStreamGroup(deadline, others);
    }

    /** Runs {@code onTrue} if the condition holds at initialize, else {@code onFalse}. */
    public static Stream<Boolean> either(Command onTrue, Command onFalse,
                                         BooleanSupplier condition) {
        Validate.notNull(onTrue, "Streams.either onTrue");
        Validate.notNull(onFalse, "Streams.either onFalse");
        Validate.notNull(condition, "Streams.either condition");
        Map<Boolean, Command> options = new HashMap<>();
        options.put(true, onTrue);
        options.put(false, onFalse);
        return new SelectStream<>(condition::getAsBoolean, options);
    }

    public static <K> Stream<Boolean> select(Supplier<K> selector, Map<K, Command> options) {
        return new SelectStream<>(selector, options);
    }

    /**
     * Step-by-step select with eager checks (duplicate keys, missing
     * pieces) and an {@code otherwise} fallback. Prefer this over
     * {@link #select} with a hand-built map:
     *
     * <pre>
     * Streams.selectBuilder(() -&gt; side)
     *         .option(Side.LEFT, collectLeft())
     *         .otherwise(park())
     *         .build();
     * </pre>
     */
    public static <K> SelectBuilder<K> selectBuilder(Supplier<K> selector) {
        return new SelectBuilder<>(selector);
    }

    /** Like {@link #selectBuilder(Supplier)}, selector set on the builder. */
    public static <K> SelectBuilder<K> selectBuilder() {
        return new SelectBuilder<>();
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
        Validate.notNull(supplier, "Streams.defer supplier");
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
        Validate.notNull(command, "Streams.proxy command");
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
        Validate.durationMs(delayMs, "Streams.notifier delayMs");
        Validate.notNull(action, "Streams.notifier action");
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
