package com.rmsftc.cmd2.frp.decorators;

import com.rmsftc.cmd2.behavior.EndCondition;
import com.rmsftc.cmd2.command.Command;
import com.rmsftc.cmd2.frp.Stream;
import com.rmsftc.cmd2.requirements.Token;
import com.rmsftc.cmd2.scheduler.ComposedStreams;
import com.rmsftc.cmd2.validation.Validate;

import java.util.function.Consumer;

/**
 * Runs a command and fires a callback once when it finally ends, however
 * it ends. Suspending does not fire it; cancelling while suspended does
 * (without ending the child a second time). The child's requirements are
 * snapshot at construction — configure the child before composing.
 */
public class CallbackStream extends Stream<Boolean> {
    private final Command child;
    private final Consumer<EndCondition> callback;
    private boolean fired;
    private boolean suspended;

    public CallbackStream(Command child, Consumer<EndCondition> callback) {
        super("Callback");
        this.child = Validate.notNull(child, "CallbackStream child");
        this.callback = Validate.notNull(callback, "CallbackStream callback");
        completeWhen(v -> v);
        ComposedStreams.markComposed(child, getName());
        addRequirements(child.getRequirements().toArray(new Token[0]));
    }

    @Override
    public void initialize() {
        super.initialize();
        fired = false;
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
        return child.execute();
    }

    @Override
    public void end(EndCondition condition) {
        if (condition == EndCondition.SUSPENDED) {
            suspended = true;
            child.end(condition);
            return;
        }
        if (suspended) {
            suspended = false;
        } else {
            child.end(condition);
        }
        if (!fired) {
            fired = true;
            callback.accept(condition);
        }
    }
}
