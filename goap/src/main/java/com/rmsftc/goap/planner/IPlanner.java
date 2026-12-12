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

    /**
     * Like {@link #plan}, but only plans whose total cost is at most
     * {@code maxCost} count. If the cheapest plan costs more, returns an
     * empty list. Use it when cost means time: measure each action's
     * seconds as its cost and cap the plan at the time you have, e.g.
     * {@code maxCost = 30} for a 30-second autonomous.
     */
    default List<GoapAction> plan(WorldState start, WorldState goal,
                                  List<GoapAction> actions, double maxCost) {
        return plan(start, goal, actions);
    }
}
