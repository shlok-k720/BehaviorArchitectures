package com.rmsftc.goap.planner;

import com.rmsftc.goap.core.GoapAction;
import com.rmsftc.goap.core.WorldState;

import java.util.List;
import java.util.Objects;

/** Finds a sequence of actions from a start state to a goal state. */
public interface IPlanner {
    /**
     * The cheapest action sequence reaching {@code goal}, or an empty list
     * if the goal already holds or cannot be reached. Use
     * {@link #planWithDiagnostics} to tell those two apart and to get
     * an explanation naming the missing fact.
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

    /**
     * Like {@link #plan(WorldState, WorldState, List, double)}, but
     * returns a {@link PlanResult}: the plan and its cost when found,
     * or a status ({@code ALREADY_SATISFIED} / {@code UNREACHABLE} /
     * {@code OVER_MAX_COST}) with an explanation naming the missing
     * fact and suggesting what to check.
     *
     * <p>The default implementation wraps {@link #plan} (re-planning
     * without the cap to distinguish unreachable from over-max-cost),
     * so custom planners get diagnostics for free; {@link AStarPlanner}
     * overrides it with a direct search.
     */
    default PlanResult planWithDiagnostics(WorldState start, WorldState goal,
                                           List<GoapAction> actions, double maxCost) {
        Objects.requireNonNull(start, "start state must not be null");
        Objects.requireNonNull(goal, "goal state must not be null");
        Objects.requireNonNull(actions, "actions must not be null");
        if (!(maxCost >= 0)) {
            throw new IllegalArgumentException(
                    "maxCost must be >= 0 and not NaN, was " + maxCost
                            + "; use Double.POSITIVE_INFINITY for no cap");
        }
        if (start.satisfies(goal)) {
            return PlanResult.alreadySatisfied(start, goal);
        }
        List<GoapAction> plan = plan(start, goal, actions, maxCost);
        if (plan == null || plan.isEmpty()) {
            if (Double.isFinite(maxCost)) {
                List<GoapAction> uncapped =
                        plan(start, goal, actions, Double.POSITIVE_INFINITY);
                if (uncapped != null && !uncapped.isEmpty()) {
                    return PlanResult.overMaxCost(start, goal,
                            planCost(start, uncapped), maxCost);
                }
            }
            return PlanResult.unreachable(start, goal, actions);
        }
        double cost = planCost(start, plan);
        if (cost > maxCost) {
            // A planner that ignores maxCost still gets honest diagnostics.
            return PlanResult.overMaxCost(start, goal, cost, maxCost);
        }
        return PlanResult.found(plan, cost);
    }

    /** {@link #planWithDiagnostics} with no cost cap. */
    default PlanResult planWithDiagnostics(WorldState start, WorldState goal,
                                           List<GoapAction> actions) {
        return planWithDiagnostics(start, goal, actions, Double.POSITIVE_INFINITY);
    }

    /** Total cost of running {@code plan} from {@code start}, effects applied in order. */
    static double planCost(WorldState start, List<GoapAction> plan) {
        WorldState state = start;
        double total = 0;
        for (GoapAction action : plan) {
            total += action.getCost(state);
            state = action.applyEffects(state);
        }
        return total;
    }
}
