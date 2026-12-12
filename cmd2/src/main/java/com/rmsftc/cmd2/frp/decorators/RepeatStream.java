package com.rmsftc.cmd2.frp.decorators;

import com.rmsftc.cmd2.behavior.EndCondition;
import com.rmsftc.cmd2.command.Command;
import com.rmsftc.cmd2.frp.Stream;
import com.rmsftc.cmd2.scheduler.ComposedStreams;

import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/** Repeats a command a fixed number of times, or until a condition holds. */
public class RepeatStream extends Stream<Boolean> {
    private final Supplier<Command> factory;
    private final int times;
    private final BooleanSupplier until;
    private Command current;
    private int completed;
    private boolean finished;

    public RepeatStream(Supplier<Command> factory, int times) {
        this(factory, times, () -> false);
    }

    public RepeatStream(Supplier<Command> factory, BooleanSupplier until) {
        this(factory, Integer.MAX_VALUE, until);
    }

    private RepeatStream(Supplier<Command> factory, int times, BooleanSupplier until) {
        super("Repeat");
        this.factory = factory;
        this.times = times;
        this.until = until;
    }

    @Override
    public void initialize() {
        completed = 0;
        finished = false;
        startCycle();
    }

    private void startCycle() {
        current = factory.get();
        ComposedStreams.markComposed(current, getName());
        addRequirements(current.getRequirements().toArray(
                new com.rmsftc.cmd2.requirements.Token[0]));
        current.initialize();
    }

    @Override
    protected Boolean compute() {
        if (finished) return true;
        if (current.execute() || current.done()) {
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
        if (current != null && !finished) {
            current.end(condition);
        }
    }
}
