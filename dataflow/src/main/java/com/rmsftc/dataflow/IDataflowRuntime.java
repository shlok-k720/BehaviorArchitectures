package com.rmsftc.dataflow;

import java.util.Map;

/**
 * A dataflow runtime instance: the clock, subscriptions, resets, and named
 * nodes. The static {@link Dataflow} facade delegates to a shared instance;
 * create your own for isolation (tests, separate graphs).
 */
public interface IDataflowRuntime {
    long tickId();

    /** Advances the clock and evaluates subscribed nodes. Once per loop. */
    void tick();

    /** Registers a stateful node's reset, run by {@link #reset()}. */
    void registerReset(Runnable resetter);

    /** Resets every stateful node. Call at OpMode init. */
    void reset();

    /** Every named node's current value, for telemetry/logging. */
    Map<String, Object> dump();
}
