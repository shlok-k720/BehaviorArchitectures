package com.rmsftc.goap.planner;

import com.rmsftc.goap.core.GoapAction;
import com.rmsftc.goap.core.WorldState;

import java.util.List;

/** Finds a sequence of actions from a start state to a goal state. */
public interface IPlanner {
    /**
     * The cheapest action sequence reaching {@code goal}, or an empty list
     * if the goal already holds or cannot be reached.
     */
    List<GoapAction> plan(WorldState start, WorldState goal, List<GoapAction> actions);
}
