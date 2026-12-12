package com.rmsftc.cmd2.frp.selectors;

import com.rmsftc.cmd2.behavior.EndCondition;
import com.rmsftc.cmd2.command.Command;
import com.rmsftc.cmd2.frp.Stream;
import com.rmsftc.cmd2.scheduler.ComposedStreams;

import java.util.function.Supplier;

/** Builds the real command at initialize, from state at start time. */
public class DeferredStream extends Stream<Boolean> {
    private final Supplier<Command> supplier;
    private Command inner;

    public DeferredStream(Supplier<Command> supplier) {
        super("Deferred");
        this.supplier = supplier;
    }

    @Override
    public void initialize() {
        inner = supplier.get();
        if (inner != null) {
            ComposedStreams.markComposed(inner, getName());
            inner.initialize();
        }
    }

    @Override
    protected Boolean compute() {
        if (inner == null) return true;
        return inner.execute() || inner.done();
    }

    @Override
    public boolean done() {
        return get();
    }

    @Override
    public void end(EndCondition condition) {
        if (inner != null) inner.end(condition);
    }
}
