package com.rmsftc.cmd2.frp.decorators;

import com.rmsftc.cmd2.behavior.EndCondition;
import com.rmsftc.cmd2.command.Command;
import com.rmsftc.cmd2.frp.Stream;
import com.rmsftc.cmd2.scheduler.ComposedStreams;

import java.util.function.Consumer;

/** Runs a command and fires a callback when it ends, however it ends. */
public class CallbackStream extends Stream<Boolean> {
    private final Command child;
    private final Consumer<EndCondition> callback;
    private boolean fired;

    public CallbackStream(Command child, Consumer<EndCondition> callback) {
        super("Callback");
        this.child = child;
        this.callback = callback;
        ComposedStreams.markComposed(child, getName());
        addRequirements(child.getRequirements().toArray(
                new com.rmsftc.cmd2.requirements.Token[0]));
    }

    @Override
    public void initialize() {
        fired = false;
        child.initialize();
    }

    @Override
    protected Boolean compute() {
        return child.execute() || child.done();
    }

    @Override
    public boolean done() {
        return get();
    }

    @Override
    public void end(EndCondition condition) {
        child.end(condition);
        if (!fired) {
            fired = true;
            callback.accept(condition);
        }
    }
}
