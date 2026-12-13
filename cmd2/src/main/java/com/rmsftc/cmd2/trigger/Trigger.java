package com.rmsftc.cmd2.trigger;

import com.rmsftc.cmd2.behavior.CommandLifecycle;
import com.rmsftc.cmd2.command.Command;
import com.rmsftc.cmd2.frp.Stream;
import com.rmsftc.cmd2.scheduler.Scheduler;
import com.rmsftc.cmd2.validation.Validate;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/**
 * A boolean condition polled every scheduler tick, with bindings that
 * schedule and cancel commands on its edges. Creating a Trigger registers
 * it with the shared scheduler automatically.
 *
 * <pre>
 * new Trigger(gamepad::a).whileTrue(intake.run());
 * new Trigger(() -&gt; shooter.atSpeed()).onTrue(feeder.feed());
 * </pre>
 *
 * <p><b>Same instance vs fresh instance.</b> The plain bindings
 * ({@link #onTrue(Command)}, {@link #whileTrue(Command)}, ...) schedule
 * the one command instance you pass, every time. That is fine for a
 * command built to restart, but a composed command (a group/decorator
 * child) or one holding per-run state must be rebuilt per press: use
 * the {@code Fresh} bindings, which take a factory and build a new
 * command on every edge:
 *
 * <pre>
 * new Trigger(gamepad::a).onTrueFresh(() -&gt; shooter.shootAll());
 * new Trigger(gamepad::b).whileTrueFresh(intake::intake);
 * </pre>
 *
 * In Kotlin: {@code trigger.onTrueFresh { shooter.shootAll() }}.
 */
public class Trigger {
    private final BooleanSupplier condition;
    private final List<Binding> bindings = new ArrayList<>();
    private boolean previous;

    /** A trigger driven by a boolean stream. */
    public Trigger(Stream<Boolean> stream) {
        this(Validate.notNull(stream, "Trigger stream")::get);
    }

    public Trigger(BooleanSupplier condition) {
        this.condition = Validate.notNull(condition, "Trigger condition");
        this.previous = condition.getAsBoolean();
        Scheduler.getInstance().addTrigger(this);
    }

    private Trigger(BooleanSupplier condition, boolean register) {
        this.condition = Validate.notNull(condition, "Trigger condition");
        this.previous = condition.getAsBoolean();
        if (register) {
            Scheduler.getInstance().addTrigger(this);
        }
    }

    public boolean get() {
        return condition.getAsBoolean();
    }

    /** Called by the scheduler every tick. */
    public void poll() {
        boolean current = condition.getAsBoolean();
        boolean rising = current && !previous;
        boolean falling = !current && previous;
        previous = current;
        for (Binding binding : new ArrayList<>(bindings)) {
            binding.update(current, rising, falling);
        }
    }

    private interface Binding {
        void update(boolean current, boolean rising, boolean falling);
    }

    private Trigger bind(Binding binding) {
        bindings.add(binding);
        return this;
    }

    private static Command checked(Command command, String what) {
        return Validate.notNull(command, what + " command");
    }

    private static Supplier<? extends Command> checkedFactory(
            Supplier<? extends Command> factory, String what) {
        return Validate.notNull(factory, what + " factory");
    }

    private static Command fresh(Supplier<? extends Command> factory, String what) {
        Command command = factory.get();
        if (command == null) {
            throw new IllegalStateException(
                    what + " factory returned null; return a fresh command"
                            + " from the factory on every edge");
        }
        return command;
    }

    /** Schedules the command on the rising edge. */
    public Trigger onTrue(Command command) {
        checked(command, "onTrue");
        return bind((current, rising, falling) -> {
            if (rising) Scheduler.getInstance().schedule(command);
        });
    }

    /** Schedules the command on the falling edge. */
    public Trigger onFalse(Command command) {
        checked(command, "onFalse");
        return bind((current, rising, falling) -> {
            if (falling) Scheduler.getInstance().schedule(command);
        });
    }

    /** Schedules the command on either edge. */
    public Trigger onChange(Command command) {
        checked(command, "onChange");
        return bind((current, rising, falling) -> {
            if (rising || falling) Scheduler.getInstance().schedule(command);
        });
    }

    /** Schedules on the rising edge, cancels on the falling edge. */
    public Trigger whileTrue(Command command) {
        checked(command, "whileTrue");
        return bind((current, rising, falling) -> {
            if (rising) Scheduler.getInstance().schedule(command);
            if (falling) Scheduler.getInstance().cancel(command);
        });
    }

    /** Schedules on the falling edge, cancels on the rising edge. */
    public Trigger whileFalse(Command command) {
        checked(command, "whileFalse");
        return bind((current, rising, falling) -> {
            if (falling) Scheduler.getInstance().schedule(command);
            if (rising) Scheduler.getInstance().cancel(command);
        });
    }

    /** Each rising edge toggles: schedule if not running, cancel if running. */
    public Trigger toggleOnTrue(Command command) {
        checked(command, "toggleOnTrue");
        return bind((current, rising, falling) -> {
            if (rising) toggle(command);
        });
    }

    /** Each falling edge toggles: schedule if not running, cancel if running. */
    public Trigger toggleOnFalse(Command command) {
        checked(command, "toggleOnFalse");
        return bind((current, rising, falling) -> {
            if (falling) toggle(command);
        });
    }

    private static void toggle(Command command) {
        Scheduler scheduler = Scheduler.getInstance();
        CommandLifecycle lifecycle = scheduler.getLifecycle(command);
        if (lifecycle == CommandLifecycle.FINISHED
                || lifecycle == CommandLifecycle.UNKNOWN) {
            scheduler.schedule(command);
        } else {
            scheduler.cancel(command);
        }
    }

    /**
     * Schedules a fresh command from the supplier on each rising edge.
     *
     * @deprecated use {@link #onTrueFresh(Supplier)} — same behavior,
     * but the name says a fresh instance is built per edge, and from
     * Kotlin {@code onTrue { ... }} is ambiguous between the Command
     * and Supplier overloads. Kept working for existing call sites.
     */
    @Deprecated
    public Trigger onTrue(Supplier<Command> supplier) {
        return onTrueFresh(supplier);
    }

    // ---- fresh-instance bindings ----------------------------------
    // Each takes a factory and builds a new command on every edge, so
    // composed/stateful commands are never reused. while/toggle forms
    // remember the instance they scheduled and cancel that instance.

    /** Builds and schedules a fresh command on each rising edge. */
    public Trigger onTrueFresh(Supplier<? extends Command> factory) {
        checkedFactory(factory, "onTrueFresh");
        return bind((current, rising, falling) -> {
            if (rising) Scheduler.getInstance().schedule(fresh(factory, "onTrueFresh"));
        });
    }

    /** Builds and schedules a fresh command on each falling edge. */
    public Trigger onFalseFresh(Supplier<? extends Command> factory) {
        checkedFactory(factory, "onFalseFresh");
        return bind((current, rising, falling) -> {
            if (falling) Scheduler.getInstance().schedule(fresh(factory, "onFalseFresh"));
        });
    }

    /** Builds and schedules a fresh command on either edge. */
    public Trigger onChangeFresh(Supplier<? extends Command> factory) {
        checkedFactory(factory, "onChangeFresh");
        return bind((current, rising, falling) -> {
            if (rising || falling) {
                Scheduler.getInstance().schedule(fresh(factory, "onChangeFresh"));
            }
        });
    }

    /**
     * Builds and schedules a fresh command on the rising edge; cancels
     * that same instance on the falling edge.
     */
    public Trigger whileTrueFresh(Supplier<? extends Command> factory) {
        checkedFactory(factory, "whileTrueFresh");
        Command[] running = {null};
        return bind((current, rising, falling) -> {
            if (rising) {
                running[0] = fresh(factory, "whileTrueFresh");
                Scheduler.getInstance().schedule(running[0]);
            }
            if (falling && running[0] != null) {
                Scheduler.getInstance().cancel(running[0]);
                running[0] = null;
            }
        });
    }

    /**
     * Builds and schedules a fresh command on the falling edge; cancels
     * that same instance on the rising edge.
     */
    public Trigger whileFalseFresh(Supplier<? extends Command> factory) {
        checkedFactory(factory, "whileFalseFresh");
        Command[] running = {null};
        return bind((current, rising, falling) -> {
            if (falling) {
                running[0] = fresh(factory, "whileFalseFresh");
                Scheduler.getInstance().schedule(running[0]);
            }
            if (rising && running[0] != null) {
                Scheduler.getInstance().cancel(running[0]);
                running[0] = null;
            }
        });
    }

    /**
     * Each rising edge toggles a fresh command: if the last built
     * instance is still running it is cancelled, otherwise a new
     * instance is built and scheduled.
     */
    public Trigger toggleOnTrueFresh(Supplier<? extends Command> factory) {
        checkedFactory(factory, "toggleOnTrueFresh");
        Command[] running = {null};
        return bind((current, rising, falling) -> {
            if (rising) running[0] = toggleFresh(factory, running[0], "toggleOnTrueFresh");
        });
    }

    /** Falling-edge form of {@link #toggleOnTrueFresh(Supplier)}. */
    public Trigger toggleOnFalseFresh(Supplier<? extends Command> factory) {
        checkedFactory(factory, "toggleOnFalseFresh");
        Command[] running = {null};
        return bind((current, rising, falling) -> {
            if (falling) running[0] = toggleFresh(factory, running[0], "toggleOnFalseFresh");
        });
    }

    private static Command toggleFresh(Supplier<? extends Command> factory,
                                       Command running, String what) {
        Scheduler scheduler = Scheduler.getInstance();
        if (running != null) {
            CommandLifecycle lifecycle = scheduler.getLifecycle(running);
            if (lifecycle != CommandLifecycle.FINISHED
                    && lifecycle != CommandLifecycle.UNKNOWN) {
                scheduler.cancel(running);
                return null;
            }
        }
        Command command = fresh(factory, what);
        scheduler.schedule(command);
        return command;
    }

    public Trigger and(Trigger other) {
        Validate.notNull(other, "Trigger.and other");
        return new Trigger(() -> this.get() && other.get());
    }

    public Trigger or(Trigger other) {
        Validate.notNull(other, "Trigger.or other");
        return new Trigger(() -> this.get() || other.get());
    }

    /** True when exactly one of this trigger and {@code other} is true. */
    public Trigger xor(Trigger other) {
        Validate.notNull(other, "Trigger.xor other");
        return new Trigger(() -> this.get() ^ other.get());
    }

    public Trigger negate() {
        return new Trigger(() -> !this.get());
    }

    /** True only after the condition has held true for {@code millis}. */
    public Trigger debounce(long millis) {
        Validate.durationMs(millis, "Trigger.debounce millis");
        long[] since = {-1};
        return new Trigger(() -> {
            if (!this.get()) {
                since[0] = -1;
                return false;
            }
            if (since[0] < 0) since[0] = System.currentTimeMillis();
            return System.currentTimeMillis() - since[0] >= millis;
        });
    }

    /** Schedules a fresh command every tick while true (level-triggered). */
    public Trigger whileTrueContinuous(Supplier<? extends Command> factory) {
        checkedFactory(factory, "whileTrueContinuous");
        return bind((current, rising, falling) -> {
            if (current) {
                Scheduler.getInstance().schedule(fresh(factory, "whileTrueContinuous"));
            }
        });
    }

    /** Schedules a fresh command every tick while false (level-triggered). */
    public Trigger whileFalseContinuous(Supplier<? extends Command> factory) {
        checkedFactory(factory, "whileFalseContinuous");
        return bind((current, rising, falling) -> {
            if (!current) {
                Scheduler.getInstance().schedule(fresh(factory, "whileFalseContinuous"));
            }
        });
    }

    /** Schedules after {@code presses} rising edges within {@code windowMs}. */
    public Trigger multiPress(int presses, long windowMs, Command command) {
        checked(command, "multiPress");
        return multiPressBinding(presses, windowMs, () -> command);
    }

    /** Fresh-instance form of {@link #multiPress(int, long, Command)}. */
    public Trigger multiPressFresh(int presses, long windowMs,
                                   Supplier<? extends Command> factory) {
        checkedFactory(factory, "multiPressFresh");
        return multiPressBinding(presses, windowMs,
                () -> fresh(factory, "multiPressFresh"));
    }

    private Trigger multiPressBinding(int presses, long windowMs,
                                      Supplier<Command> command) {
        Validate.atLeastOne(presses, "multiPress presses");
        Validate.durationMs(windowMs, "multiPress windowMs");
        long[] firstAt = {-1};
        int[] count = {0};
        return bind((current, rising, falling) -> {
            if (!rising) return;
            long now = System.currentTimeMillis();
            if (firstAt[0] < 0 || now - firstAt[0] > windowMs) {
                firstAt[0] = now;
                count[0] = 0;
            }
            count[0]++;
            if (count[0] >= presses) {
                count[0] = 0;
                firstAt[0] = -1;
                Scheduler.getInstance().schedule(command.get());
            }
        });
    }
}
