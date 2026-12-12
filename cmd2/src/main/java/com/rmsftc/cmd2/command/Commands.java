package com.rmsftc.cmd2.command;

import com.rmsftc.cmd2.frp.Stream;
import com.rmsftc.cmd2.frp.Streams;
import com.rmsftc.cmd2.frp.group.ParallelStreamGroup;
import com.rmsftc.cmd2.frp.group.ParallelDeadlineStreamGroup;
import com.rmsftc.cmd2.frp.group.ParallelRaceStreamGroup;
import com.rmsftc.cmd2.frp.group.SequentialStreamGroup;
import com.rmsftc.cmd2.requirements.Token;

import java.util.HashMap;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import com.rmsftc.cmd2.frp.ProxyStream;
import com.rmsftc.cmd2.frp.SelectStream;
import com.rmsftc.cmd2.frp.WaitStream;
import com.rmsftc.cmd2.frp.WaitUntilStream;

/**
 * Factory methods for common stream commands. FRP is cmd2's main way of
 * making commands, so everything here returns a {@link Stream} — which is
 * a command, scheduled the same way. Plain {@link CommandBase} remains
 * the fallback for lifecycle-shaped logic.
 */
public final class Commands {
    private Commands() {
    }

    /** A stream source as a command. */
    public static <T> Stream<T> stream(Supplier<T> supplier, Token... requirements) {
        return Streams.source(supplier).requiring(requirements);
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
