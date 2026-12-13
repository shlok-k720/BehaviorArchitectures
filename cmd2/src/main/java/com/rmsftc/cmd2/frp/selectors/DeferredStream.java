package com.rmsftc.cmd2.frp.selectors;

import com.rmsftc.cmd2.behavior.EndCondition;
import com.rmsftc.cmd2.command.Command;
import com.rmsftc.cmd2.frp.Stream;
import com.rmsftc.cmd2.scheduler.ComposedStreams;
import com.rmsftc.cmd2.validation.Validate;

import java.util.function.Supplier;

/**
 * Builds the real command at initialize, from state at start time. The
 * built command's requirements are not claimed by this stream (they are
 * unknown until initialize) — declare them on the result with
 * {@code requiring(...)} if they matter for conflicts.
 */
public class DeferredStream extends Stream<Boolean> {
    private final Supplier<Command> supplier;
    private Command inner;
    private boolean suspended;

    public DeferredStream(Supplier<Command> supplier) {
        super("Deferred");
        this.supplier = Validate.notNull(supplier, "DeferredStream supplier");
        completeWhen(v -> v);
    }

    @Override
    public void initialize() {
        super.initialize();
        suspended = false;
        inner = supplier.get();
        if (inner != null) {
            ComposedStreams.markComposed(inner, getName());
            inner.initialize();
        }
    }

    @Override
    public void resume() {
        super.resume();
        if (suspended) {
            suspended = false;
            if (inner != null) inner.resume();
        }
    }

    @Override
    protected Boolean compute() {
        if (inner == null) return true;
        return inner.execute();
    }

    @Override
    public void end(EndCondition condition) {
        if (inner == null) return;
        if (suspended && condition != EndCondition.SUSPENDED) {
            suspended = false;
            return;
        }
        suspended = condition == EndCondition.SUSPENDED;
        inner.end(condition);
    }
}
