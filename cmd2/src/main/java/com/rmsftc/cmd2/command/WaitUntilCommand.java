package com.rmsftc.cmd2.command;

import com.rmsftc.cmd2.frp.Stream;

import java.util.function.BooleanSupplier;

/** A stream that finishes as soon as the condition becomes true. */
public class WaitUntilCommand extends Stream<Boolean> {
    private final BooleanSupplier condition;

    public WaitUntilCommand(BooleanSupplier condition) {
        super("WaitUntil");
        this.condition = condition;
    }

    @Override
    protected Boolean compute() {
        return condition.getAsBoolean();
    }

    @Override
    public boolean done() {
        return get();
    }
}
