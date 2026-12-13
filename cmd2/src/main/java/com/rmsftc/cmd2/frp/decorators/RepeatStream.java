package com.rmsftc.cmd2.frp.decorators;

import com.rmsftc.cmd2.behavior.EndCondition;
import com.rmsftc.cmd2.command.Command;
import com.rmsftc.cmd2.frp.Stream;
import com.rmsftc.cmd2.requirements.Token;
import com.rmsftc.cmd2.scheduler.ComposedStreams;
import com.rmsftc.cmd2.validation.Validate;

import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/**
 * Repeats a command a fixed number of times, or until a condition holds.
 * Each cycle builds a fresh command from the factory. The cycles'
 * requirements are added as each cycle starts — after the scheduler has
 * resolved conflicts for this stream — so declare them up front with
 * {@code requiring(...)} on the result if they matter for conflicts.
 */
public class RepeatStream extends Stream<Boolean> {
    private final Supplier<Command> factory;
    private final int times;
    private final BooleanSupplier until;
    private Command current;
    private int completed;
    private boolean finished;
    private boolean suspended;

    public RepeatStream(Supplier<Command> factory, int times) {
        this(factory, times, () -> false);
    }

    public RepeatStream(Supplier<Command> factory, BooleanSupplier until) {
        this(factory, Integer.MAX_VALUE, until);
    }

    private RepeatStream(Supplier<Command> factory, int times, BooleanSupplier until) {
        super("Repeat");
        this.factory = Validate.notNull(factory, "RepeatStream factory");
        if (times < 0) {
            throw new IllegalArgumentException(
                    "RepeatStream times must not be negative (was " + times
                            + "); pass 0 to finish immediately or a positive count");
        }
        this.times = times;
        this.until = Validate.notNull(until, "RepeatStream until");
        completeWhen(v -> v);
    }

    @Override
    public void initialize() {
        super.initialize();
        completed = 0;
        finished = false;
        suspended = false;
        if (times <= 0) {
            finished = true;
            current = null;
            return;
        }
        startCycle();
    }

    @Override
    public void resume() {
        super.resume();
        if (suspended) {
            suspended = false;
            if (current != null && !finished) current.resume();
        }
    }

    private void startCycle() {
        current = factory.get();
        if (current == null) {
            throw new IllegalStateException(
                    "RepeatStream factory returned null; return a fresh command"
                            + " from the factory on every cycle");
        }
        ComposedStreams.markComposed(current, getName());
        addRequirements(current.getRequirements().toArray(new Token[0]));
        current.initialize();
    }

    @Override
    protected Boolean compute() {
        if (finished) return true;
        if (current.execute()) {
            current.end(EndCondition.NATURALLY);
            completed++;
            if (completed >= times || until.getAsBoolean()) {
                finished = true;
            } else {
                startCycle();
            }
        }
        return finished;
    }

    @Override
    public boolean done() {
        return finished;
    }

    @Override
    public void end(EndCondition condition) {
        if (current == null || finished) return;
        if (suspended && condition != EndCondition.SUSPENDED) {
            suspended = false;
            return;
        }
        suspended = condition == EndCondition.SUSPENDED;
        current.end(condition);
    }
}
