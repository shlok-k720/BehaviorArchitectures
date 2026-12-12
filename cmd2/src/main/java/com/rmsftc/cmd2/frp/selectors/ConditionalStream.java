package com.rmsftc.cmd2.frp.selectors;

import com.rmsftc.cmd2.behavior.EndCondition;
import com.rmsftc.cmd2.command.Command;
import com.rmsftc.cmd2.frp.Stream;
import com.rmsftc.cmd2.scheduler.ComposedStreams;

import java.util.function.BooleanSupplier;

/** Runs one of two commands, chosen by a condition at initialize. */
public class ConditionalStream extends Stream<Boolean> {
    private final Command onTrue;
    private final Command onFalse;
    private final BooleanSupplier condition;
    private Command chosen;

    public ConditionalStream(Command onTrue, Command onFalse, BooleanSupplier condition) {
        super("Conditional");
        this.onTrue = onTrue;
        this.onFalse = onFalse;
        this.condition = condition;
        ComposedStreams.markComposed(onTrue, getName());
        ComposedStreams.markComposed(onFalse, getName());
        addRequirements(onTrue.getRequirements().toArray(
                new com.rmsftc.cmd2.requirements.Token[0]));
        addRequirements(onFalse.getRequirements().toArray(
                new com.rmsftc.cmd2.requirements.Token[0]));
    }

    @Override
    public void initialize() {
        chosen = condition.getAsBoolean() ? onTrue : onFalse;
        chosen.initialize();
    }

    @Override
    protected Boolean compute() {
        return chosen.execute() || chosen.done();
    }

    @Override
    public boolean done() {
        return get();
    }

    @Override
    public void end(EndCondition condition) {
        if (chosen != null) chosen.end(condition);
    }
}
