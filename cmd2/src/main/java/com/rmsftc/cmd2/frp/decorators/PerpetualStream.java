package com.rmsftc.cmd2.frp.decorators;

import com.rmsftc.cmd2.behavior.EndCondition;
import com.rmsftc.cmd2.command.Command;
import com.rmsftc.cmd2.frp.Stream;
import com.rmsftc.cmd2.scheduler.ComposedStreams;

/** Runs a command forever, restarting it each time it finishes. */
public class PerpetualStream extends Stream<Boolean> {
    private final Command child;

    public PerpetualStream(Command child) {
        super("Perpetual");
        this.child = child;
        ComposedStreams.markComposed(child, getName());
        addRequirements(child.getRequirements().toArray(
                new com.rmsftc.cmd2.requirements.Token[0]));
    }

    @Override
    public void initialize() {
        child.initialize();
    }

    @Override
    protected Boolean compute() {
        if (child.execute() || child.done()) {
            child.end(EndCondition.NATURALLY);
            child.initialize();
        }
        return false;
    }

    @Override
    public boolean done() {
        return false;
    }

    @Override
    public void end(EndCondition condition) {
        child.end(condition);
    }
}
