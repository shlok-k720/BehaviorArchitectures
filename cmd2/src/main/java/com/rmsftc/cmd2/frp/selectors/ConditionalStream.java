package com.rmsftc.cmd2.frp.selectors;

import com.rmsftc.cmd2.behavior.EndCondition;
import com.rmsftc.cmd2.command.Command;
import com.rmsftc.cmd2.frp.Stream;
import com.rmsftc.cmd2.requirements.Token;
import com.rmsftc.cmd2.scheduler.ComposedStreams;
import com.rmsftc.cmd2.validation.Validate;

import java.util.function.BooleanSupplier;

/**
 * Runs one of two commands, chosen by a condition at initialize. Both
 * candidates' requirements are snapshot at construction — configure them
 * before composing.
 */
public class ConditionalStream extends Stream<Boolean> {
    private final Command onTrue;
    private final Command onFalse;
    private final BooleanSupplier condition;
    private Command chosen;
    private boolean suspended;

    public ConditionalStream(Command onTrue, Command onFalse, BooleanSupplier condition) {
        super("Conditional");
        this.onTrue = Validate.notNull(onTrue, "ConditionalStream onTrue");
        this.onFalse = Validate.notNull(onFalse, "ConditionalStream onFalse");
        this.condition = Validate.notNull(condition, "ConditionalStream condition");
        completeWhen(v -> v);
        ComposedStreams.markComposed(onTrue, getName());
        ComposedStreams.markComposed(onFalse, getName());
        addRequirements(onTrue.getRequirements().toArray(new Token[0]));
        addRequirements(onFalse.getRequirements().toArray(new Token[0]));
    }

    @Override
    public void initialize() {
        super.initialize();
        suspended = false;
        chosen = condition.getAsBoolean() ? onTrue : onFalse;
        chosen.initialize();
    }

    @Override
    public void resume() {
        super.resume();
        if (suspended) {
            suspended = false;
            if (chosen != null) chosen.resume();
        }
    }

    @Override
    protected Boolean compute() {
        return chosen.execute();
    }

    @Override
    public void end(EndCondition condition) {
        if (chosen == null) return;
        if (suspended && condition != EndCondition.SUSPENDED) {
            suspended = false;
            return;
        }
        suspended = condition == EndCondition.SUSPENDED;
        chosen.end(condition);
    }
}
