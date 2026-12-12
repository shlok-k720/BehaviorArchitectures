package com.rmsftc.cmd2.command;

import com.rmsftc.cmd2.behavior.EndCondition;

import java.util.function.BooleanSupplier;

/** Finishes as soon as the condition becomes true. */
public class WaitUntilCommand extends CommandBase {
    private final BooleanSupplier condition;

    public WaitUntilCommand(BooleanSupplier condition) {
        super("WaitUntil");
        this.condition = condition;
    }

    @Override
    public void initialize() {
    }

    @Override
    public void execute() {
    }

    @Override
    public boolean done() {
        return condition.getAsBoolean();
    }

    @Override
    public void end(EndCondition endCondition) {
    }
}
