package com.rmsftc.cmd2.trigger;

import com.rmsftc.cmd2.behavior.CommandLifecycle;
import com.rmsftc.cmd2.command.Command;
import com.rmsftc.cmd2.frp.Stream;
import com.rmsftc.cmd2.scheduler.Scheduler;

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
 */
public class Trigger {
    private final BooleanSupplier condition;
    private final List<Binding> bindings = new ArrayList<>();
    private boolean previous;

    /** A trigger driven by a boolean stream. */
    public Trigger(Stream<Boolean> stream) {
        this(stream::get);
    }

    public Trigger(BooleanSupplier condition) {
        this.condition = condition;
        this.previous = condition.getAsBoolean();
        Scheduler.getInstance().addTrigger(this);
    }

    private Trigger(BooleanSupplier condition, boolean register) {
        this.condition = condition;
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

    /** Schedules the command on the rising edge. */
    public Trigger onTrue(Command command) {
        return bind((current, rising, falling) -> {
            if (rising) Scheduler.getInstance().schedule(command);
        });
    }

    /** Schedules the command on the falling edge. */
    public Trigger onFalse(Command command) {
        return bind((current, rising, falling) -> {
            if (falling) Scheduler.getInstance().schedule(command);
        });
    }

    /** Schedules the command on either edge. */
    public Trigger onChange(Command command) {
        return bind((current, rising, falling) -> {
            if (rising || falling) Scheduler.getInstance().schedule(command);
        });
    }

    /** Schedules on the rising edge, cancels on the falling edge. */
    public Trigger whileTrue(Command command) {
        return bind((current, rising, falling) -> {
            if (rising) Scheduler.getInstance().schedule(command);
            if (falling) Scheduler.getInstance().cancel(command);
        });
    }

    /** Schedules on the falling edge, cancels on the rising edge. */
    public Trigger whileFalse(Command command) {
        return bind((current, rising, falling) -> {
            if (falling) Scheduler.getInstance().schedule(command);
            if (rising) Scheduler.getInstance().cancel(command);
        });
    }

    /** Each rising edge toggles: schedule if not running, cancel if running. */
    public Trigger toggleOnTrue(Command command) {
        return bind((current, rising, falling) -> {
            if (!rising) return;
            Scheduler scheduler = Scheduler.getInstance();
            CommandLifecycle lifecycle = scheduler.getLifecycle(command);
            if (lifecycle == CommandLifecycle.FINISHED
                    || lifecycle == CommandLifecycle.UNKNOWN) {
                scheduler.schedule(command);
            } else {
                scheduler.cancel(command);
            }
        });
    }

    /** Schedules a fresh command from the supplier on each rising edge. */
    public Trigger onTrue(Supplier<Command> supplier) {
        return bind((current, rising, falling) -> {
            if (rising) Scheduler.getInstance().schedule(supplier.get());
        });
    }

    public Trigger and(Trigger other) {
        return new Trigger(() -> this.get() && other.get());
    }

    public Trigger or(Trigger other) {
        return new Trigger(() -> this.get() || other.get());
    }

    public Trigger negate() {
        return new Trigger(() -> !this.get());
    }

    /** True only after the condition has held true for {@code millis}. */
    public Trigger debounce(long millis) {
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

    /** Each falling edge toggles: schedule if not running, cancel if running. */
    public Trigger toggleOnFalse(Command command) {
        return bind((current, rising, falling) -> {
            if (!falling) return;
            Scheduler scheduler = Scheduler.getInstance();
            CommandLifecycle lifecycle = scheduler.getLifecycle(command);
            if (lifecycle == CommandLifecycle.FINISHED
                    || lifecycle == CommandLifecycle.UNKNOWN) {
                scheduler.schedule(command);
            } else {
                scheduler.cancel(command);
            }
        });
    }

    /** Schedules a fresh command every tick while true (level-triggered). */
    public Trigger whileTrueContinuous(Supplier<Command> supplier) {
        return bind((current, rising, falling) -> {
            if (current) Scheduler.getInstance().schedule(supplier.get());
        });
    }

    /** Schedules after {@code presses} rising edges within {@code windowMs}. */
    public Trigger multiPress(int presses, long windowMs, Command command) {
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
                Scheduler.getInstance().schedule(command);
            }
        });
    }
}
