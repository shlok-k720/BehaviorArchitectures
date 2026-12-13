package com.rmsftc.cmd2.frp;

import com.rmsftc.cmd2.behavior.EndCondition;
import com.rmsftc.cmd2.requirements.Token;
import com.rmsftc.cmd2.validation.Validate;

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
    private final Runnable onResume;
    private boolean suspended;

    public FunctionalStream(String name, Runnable onStart, Runnable onLoop,
                            BooleanSupplier doneWhen, Consumer<EndCondition> onEnd,
                            Token... requirements) {
        this(name, onStart, onLoop, doneWhen, onEnd, () -> {
        }, requirements);
    }

    public FunctionalStream(String name, Runnable onStart, Runnable onLoop,
                            BooleanSupplier doneWhen, Consumer<EndCondition> onEnd,
                            Runnable onResume, Token... requirements) {
        super(name);
        this.onStart = Validate.notNull(onStart, "FunctionalStream onStart");
        this.onLoop = Validate.notNull(onLoop, "FunctionalStream onLoop");
        this.doneWhen = Validate.notNull(doneWhen, "FunctionalStream doneWhen");
        this.onEnd = Validate.notNull(onEnd, "FunctionalStream onEnd");
        this.onResume = Validate.notNull(onResume, "FunctionalStream onResume");
        completeWhen(v -> v);
        addRequirements(requirements);
    }

    @Override
    public void initialize() {
        super.initialize();
        suspended = false;
        onStart.run();
    }

    @Override
    public void resume() {
        super.resume();
        if (suspended) {
            suspended = false;
            onResume.run();
        }
    }

    @Override
    protected Boolean compute() {
        onLoop.run();
        return doneWhen.getAsBoolean();
    }

    @Override
    public void end(EndCondition condition) {
        if (suspended && condition != EndCondition.SUSPENDED) {
            // Already ended with SUSPENDED; do not end a second time.
            suspended = false;
            return;
        }
        suspended = condition == EndCondition.SUSPENDED;
        onEnd.accept(condition);
    }
}
