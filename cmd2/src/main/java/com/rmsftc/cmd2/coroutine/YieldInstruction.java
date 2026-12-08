package com.rmsftc.cmd2.coroutine;

import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

@FunctionalInterface
public interface YieldInstruction extends BooleanSupplier, Supplier<Boolean> {
    boolean isReady();
    @Override
    default boolean getAsBoolean() {
        return isReady();
    }

    @Override
    default Boolean get() {
        return isReady();
    }

    static YieldInstruction waitForSeconds(double seconds) {
        long endTime = System.nanoTime() + (long) (seconds * 1_000_000_000L);
        return () -> System.nanoTime() >= endTime;
    }

    static YieldInstruction waitUntil(BooleanSupplier condition) {
        return condition::getAsBoolean;
    }

    static YieldInstruction nextTick() {
        return () -> true;
    }
}