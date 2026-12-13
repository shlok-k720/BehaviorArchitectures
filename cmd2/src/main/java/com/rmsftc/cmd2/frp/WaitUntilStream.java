package com.rmsftc.cmd2.frp;

import com.rmsftc.cmd2.validation.Validate;

import java.util.function.BooleanSupplier;

/** A stream that finishes as soon as the condition becomes true. */
public class WaitUntilStream extends Stream<Boolean> {
    private final BooleanSupplier condition;

    public WaitUntilStream(BooleanSupplier condition) {
        super("WaitUntil");
        this.condition = Validate.notNull(condition, "WaitUntilStream condition");
        completeWhen(v -> v);
    }

    @Override
    protected Boolean compute() {
        return condition.getAsBoolean();
    }
}
