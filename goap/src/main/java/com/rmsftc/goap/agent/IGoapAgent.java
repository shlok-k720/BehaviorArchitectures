package com.rmsftc.goap.agent;

import com.rmsftc.goap.core.GoapAction;

import java.util.List;

/** A GOAP agent: senses, plans, executes, replans. Tick once per loop. */
public interface IGoapAgent {
    void tick();

    boolean goalReached();

    GoapAction currentAction();

    List<GoapAction> currentPlan();

    int replans();

    GoapGoal activeGoal();
}
