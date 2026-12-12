package com.rmsftc.cmd2.frp;

import com.rmsftc.cmd2.behavior.EndCondition;
import com.rmsftc.cmd2.requirements.Token;

import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * A stream built from lambdas: start, loop, done, end. The primitive the
 * {@link Streams} factories are built on.
 */
public class FunctionalStream extends Stream<Boolean> {
    private final Runnable onStart;
    private final Runnable onLoop;
    private final BooleanSupplier doneWhen;
    private final Consumer<EndCondition> onEnd;

    public FunctionalStream(String name, Runnable onStart, Runnable onLoop,
                            BooleanSupplier doneWhen, Consumer<EndCondition> onEnd,
                            Token... requirements) {
        super(name);
        this.onStart = onStart;
        this.onLoop = onLoop;
        this.doneWhen = doneWhen;
        this.onEnd = onEnd;
        addRequirements(requirements);
    }

    @Override
    public void initialize() {
        onStart.run();
    }

    @Override
    protected Boolean compute() {
        onLoop.run();
        return doneWhen.getAsBoolean();
    }

    @Override
    public boolean done() {
        return get();
    }

    @Override
    public void end(EndCondition condition) {
        onEnd.accept(condition);
    }
}
