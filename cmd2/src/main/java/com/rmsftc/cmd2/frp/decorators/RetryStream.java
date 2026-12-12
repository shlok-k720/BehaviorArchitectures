package com.rmsftc.cmd2.frp.decorators;

import com.rmsftc.cmd2.behavior.EndCondition;
import com.rmsftc.cmd2.command.Command;
import com.rmsftc.cmd2.frp.Stream;
import com.rmsftc.cmd2.scheduler.ComposedStreams;

import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/**
 * Runs a command, checks a success condition when it finishes, and
 * retries up to {@code maxRetries} times. Total attempts = 1 + maxRetries.
 * Exhausting retries finishes normally. (Marrow/SolversLib RetryCommand.)
 */
public class RetryStream extends Stream<Boolean> {
    private final Supplier<Command> factory;
    private final BooleanSupplier success;
    private final int maxRetries;
    private Command current;
    private int attempts;
    private boolean finished;

    public RetryStream(Supplier<Command> factory, BooleanSupplier success, int maxRetries) {
        super("Retry");
        if (maxRetries < 0) throw new IllegalArgumentException("maxRetries < 0");
        this.factory = factory;
        this.success = success;
        this.maxRetries = maxRetries;
    }

    @Override
    public void initialize() {
        attempts = 0;
        finished = false;
        startAttempt();
    }

    private void startAttempt() {
        current = factory.get();
        ComposedStreams.markComposed(current, getName());
        addRequirements(current.getRequirements().toArray(
                new com.rmsftc.cmd2.requirements.Token[0]));
        current.initialize();
        attempts++;
    }

    @Override
    protected Boolean compute() {
        if (finished) return true;
        boolean childDone = current.execute() || current.done();
        if (childDone) {
            current.end(EndCondition.NATURALLY);
            if (success.getAsBoolean() || attempts > maxRetries) {
                finished = true;
            } else {
                startAttempt();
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
