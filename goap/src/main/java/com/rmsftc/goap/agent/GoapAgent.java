package com.rmsftc.goap.agent;

import com.rmsftc.goap.core.GoapAction;
import com.rmsftc.goap.inspect.GoapSnapshot;

import java.util.List;

/** A GOAP agent: senses, plans, executes, replans. Tick once per loop. */
public interface GoapAgent {
    void tick();

    boolean goalReached();

    GoapAction currentAction();

    List<GoapAction> currentPlan();

    int replans();

    GoapGoal activeGoal();

    /**
     * A read-only snapshot of this agent right now: active goal, current
     * plan, replans, and (for {@link GoapAgentImpl}) why the last plan
     * attempt ended the way it did. Never ticks, senses, or replans, so
     * it is safe to call from a dashboard thread.
     */
    default GoapSnapshot snapshot() {
        return GoapSnapshot.of(this);
    }
}
