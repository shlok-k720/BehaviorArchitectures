package com.rmsftc.cmd2.command;

import com.rmsftc.cmd2.group.ParallelCommandGroup;
import com.rmsftc.cmd2.group.ParallelDeadlineGroup;
import com.rmsftc.cmd2.group.ParallelRaceGroup;
import com.rmsftc.cmd2.group.SequentialCommandGroup;
import com.rmsftc.cmd2.requirements.Token;

import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/** Factory methods for common commands, modeled on WPILib/SolversLib. */
public final class Commands {
    private Commands() {
    }

    /** Runs {@code action} once, then finishes. */
    public static CommandBase runOnce(Runnable action, Token... requirements) {
        CommandBase command = new CommandBase("RunOnce") {
            @Override
            public void initialize() {
                action.run();
            }

            @Override
            public boolean done() {
                return true;
            }
        };
        command.addRequirements(requirements);
        return command;
    }

    /** Runs {@code action} every tick, forever (until interrupted). */
    public static CommandBase run(Runnable action, Token... requirements) {
        CommandBase command = new CommandBase("Run") {
            @Override
            protected void loop() {
                action.run();
            }
        };
        command.addRequirements(requirements);
        return command;
    }

    /** Runs {@code start} once, then idles until interrupted; {@code end} on stop. */
    public static CommandBase startEnd(Runnable start, Runnable end, Token... requirements) {
        CommandBase command = new CommandBase("StartEnd") {
            @Override
            public void initialize() {
                start.run();
            }

            @Override
            public void end(com.rmsftc.cmd2.behavior.EndCondition condition) {
                end.run();
            }
        };
        command.addRequirements(requirements);
        return command;
    }

    /** Runs {@code action} every tick; {@code end} on stop. */
    public static CommandBase runEnd(Runnable action, Runnable end, Token... requirements) {
        CommandBase command = new CommandBase("RunEnd") {
            @Override
            protected void loop() {
                action.run();
            }

            @Override
            public void end(com.rmsftc.cmd2.behavior.EndCondition condition) {
                end.run();
            }
        };
        command.addRequirements(requirements);
        return command;
    }

    public static CommandBase waitMs(long millis) {
        return new WaitCommand(millis);
    }

    public static CommandBase waitUntil(BooleanSupplier condition) {
        return new WaitUntilCommand(condition);
    }

    /** Does nothing and finishes immediately. */
    public static CommandBase none() {
        return runOnce(() -> {
        });
    }

    /** Does nothing and never finishes. */
    public static CommandBase idle(Token... requirements) {
        CommandBase command = new CommandBase("Idle") {
        };
        command.addRequirements(requirements);
        return command;
    }

    public static CommandBase print(String message) {
        return runOnce(() -> System.out.println(message));
    }

    public static CommandBase sequence(Command... commands) {
        return new SequentialCommandGroup(commands);
    }

    public static CommandBase parallel(Command... commands) {
        return new ParallelCommandGroup(commands);
    }

    public static CommandBase race(Command... commands) {
        return new ParallelRaceGroup(commands);
    }

    public static CommandBase deadline(Command deadline, Command... others) {
        return new ParallelDeadlineGroup(deadline, others);
    }

    /** Runs {@code onTrue} if the condition holds at initialize, else {@code onFalse}. */
    public static CommandBase either(Command onTrue, Command onFalse, BooleanSupplier condition) {
        Map<Boolean, Command> options = new java.util.HashMap<>();
        options.put(true, onTrue);
        options.put(false, onFalse);
        return new SelectCommand<>(condition::getAsBoolean, options);
    }

    public static <K> CommandBase select(Supplier<K> selector, Map<K, Command> options) {
        return new SelectCommand<>(selector, options);
    }

    /**
     * Builds the real command from the supplier when this command
     * initializes, then runs it. For decisions that depend on state at
     * start time, not build time.
     */
    public static CommandBase defer(Supplier<Command> supplier) {
        return new CommandBase("Defer") {
            private Command inner;

            @Override
            public void initialize() {
                inner = supplier.get();
                if (inner != null) inner.initialize();
            }

            @Override
            protected void loop() {
                if (inner != null) inner.execute();
            }

            @Override
            public boolean done() {
                return inner == null || inner.done();
            }

            @Override
            public void end(com.rmsftc.cmd2.behavior.EndCondition condition) {
                if (inner != null) inner.end(condition);
            }
        };
    }

    /** A stream source as a command. FRP is cmd2's main authoring style. */
    public static <T> com.rmsftc.cmd2.frp.Stream<T> stream(
            java.util.function.Supplier<T> supplier, Token... requirements) {
        return com.rmsftc.cmd2.frp.Streams.source(supplier).requiring(requirements);
    }

    /** Schedules the command directly and waits for it. See {@link ProxyCommand}. */
    public static CommandBase proxy(Command command) {
        return new ProxyCommand(command);
    }
}
