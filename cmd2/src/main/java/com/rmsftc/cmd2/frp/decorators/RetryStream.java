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
 * Runs a command, checks a success condition when it finishes, and
 * retries up to {@code maxRetries} times. Total attempts = 1 + maxRetries.
 * Exhausting retries finishes normally. (Marrow/SolversLib RetryCommand.)
 * Attempts' requirements are added as each attempt starts — declare them
 * up front with {@code requiring(...)} on the result if they matter for
 * conflicts.
 */
public class RetryStream extends Stream<Boolean> {
    private final Supplier<Command> factory;
    private final BooleanSupplier success;
    private final int maxRetries;
    private Command current;
    private int attempts;
    private boolean finished;
    private boolean suspended;

    public RetryStream(Supplier<Command> factory, BooleanSupplier success, int maxRetries) {
        super("Retry");
        if (maxRetries < 0) {
            throw new IllegalArgumentException(
                    "RetryStream maxRetries must not be negative (was " + maxRetries
                            + "); pass 0 for a single attempt or more to allow retries");
        }
        this.factory = Validate.notNull(factory, "RetryStream factory");
        this.success = Validate.notNull(success, "RetryStream success");
        this.maxRetries = maxRetries;
        completeWhen(v -> v);
    }

    @Override
    public void initialize() {
        super.initialize();
        attempts = 0;
        finished = false;
        suspended = false;
        startAttempt();
    }

    @Override
    public void resume() {
        super.resume();
        if (suspended) {
            suspended = false;
            if (current != null && !finished) current.resume();
        }
    }

    private void startAttempt() {
        current = factory.get();
        if (current == null) {
            throw new IllegalStateException(
                    "RetryStream factory returned null; return a fresh command"
                            + " from the factory on every attempt");
        }
        ComposedStreams.markComposed(current, getName());
        addRequirements(current.getRequirements().toArray(new Token[0]));
        current.initialize();
        attempts++;
    }

    @Override
    protected Boolean compute() {
        if (finished) return true;
        if (current.execute()) {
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
        if (current == null || finished) return;
        if (suspended && condition != EndCondition.SUSPENDED) {
            suspended = false;
            return;
        }
        suspended = condition == EndCondition.SUSPENDED;
        current.end(condition);
    }
}
