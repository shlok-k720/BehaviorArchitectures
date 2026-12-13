package com.rmsftc.cmd2.frp.decorators;

import com.rmsftc.cmd2.behavior.EndCondition;
import com.rmsftc.cmd2.command.Command;
import com.rmsftc.cmd2.frp.Stream;
import com.rmsftc.cmd2.requirements.Token;
import com.rmsftc.cmd2.scheduler.ComposedStreams;
import com.rmsftc.cmd2.validation.Validate;

/**
 * Runs a command forever, restarting it each time it finishes. The
 * child's requirements are snapshot at construction — configure the
 * child before composing.
 */
public class PerpetualStream extends Stream<Boolean> {
    private final Command child;
    private boolean suspended;

    public PerpetualStream(Command child) {
        super("Perpetual");
        this.child = Validate.notNull(child, "PerpetualStream child");
        completeWhen(v -> v);
        ComposedStreams.markComposed(child, getName());
        addRequirements(child.getRequirements().toArray(new Token[0]));
    }

    @Override
    public void initialize() {
        super.initialize();
        suspended = false;
        child.initialize();
    }

    @Override
    public void resume() {
        super.resume();
        if (suspended) {
            suspended = false;
            child.resume();
        }
    }

    @Override
    protected Boolean compute() {
        if (child.execute()) {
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
        if (suspended && condition != EndCondition.SUSPENDED) {
            suspended = false;
            return;
        }
        suspended = condition == EndCondition.SUSPENDED;
        child.end(condition);
    }
}
