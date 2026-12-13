package com.rmsftc.goap.planner;

import com.rmsftc.goap.core.GoapAction;
import com.rmsftc.goap.core.WorldState;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.PriorityQueue;

/**
 * A* search over world states, cheapest total action cost wins.
 * Action costs must be {@code >= 0} (validated by
 * {@link GoapAction#getCost(WorldState)} and re-checked here);
 * {@code maxCost} must be {@code >= 0} too.
 *
 * <p>{@link #planWithDiagnostics} additionally explains failure: an
 * unreachable goal names the missing fact no action produces, and an
 * over-cap goal reports the cheapest cost found.
 */
public final class AStarPlanner implements IPlanner {
    @Override
    public List<GoapAction> plan(WorldState start, WorldState goal,
                                 List<GoapAction> actions) {
        return plan(start, goal, actions, Double.POSITIVE_INFINITY);
    }

    @Override
    public List<GoapAction> plan(WorldState start, WorldState goal,
                                 List<GoapAction> actions, double maxCost) {
        return planWithDiagnostics(start, goal, actions, maxCost).getActions();
    }

    @Override
    public PlanResult planWithDiagnostics(WorldState start, WorldState goal,
                                          List<GoapAction> actions, double maxCost) {
        Objects.requireNonNull(start, "start state must not be null");
        Objects.requireNonNull(goal, "goal state must not be null");
        Objects.requireNonNull(actions, "actions must not be null");
        for (int i = 0; i < actions.size(); i++) {
            if (actions.get(i) == null) {
                throw new IllegalArgumentException(
                        "actions[" + i + "] is null; remove it or build the "
                                + "action before planning");
            }
        }
        if (!(maxCost >= 0)) {
            throw new IllegalArgumentException(
                    "maxCost must be >= 0 and not NaN, was " + maxCost
                            + "; use Double.POSITIVE_INFINITY for no cap");
        }
        if (start.satisfies(goal)) {
            return PlanResult.alreadySatisfied(start, goal);
        }
        SearchOutcome outcome = search(start, goal, actions, maxCost);
        if (outcome != null) {
            return PlanResult.found(outcome.actions, outcome.cost);
        }
        if (Double.isFinite(maxCost)) {
            // Distinguish "too expensive" from "impossible": one more
            // search without the cap. GOAP graphs here are small, and
            // this only runs on failure.
            SearchOutcome uncapped =
                    search(start, goal, actions, Double.POSITIVE_INFINITY);
            if (uncapped != null) {
                return PlanResult.overMaxCost(start, goal, uncapped.cost, maxCost);
            }
        }
        return PlanResult.unreachable(start, goal, actions);
    }

    /** Cheapest plan within {@code maxCost}, or null if there is none. */
    private SearchOutcome search(WorldState start, WorldState goal,
                                 List<GoapAction> actions, double maxCost) {
        PriorityQueue<Node> open = new PriorityQueue<>(
                Comparator.comparingDouble(node -> node.cost));
        Map<WorldState, Double> best = new HashMap<>();
        open.add(new Node(start, null, null, 0));
        best.put(start, 0.0);
        while (!open.isEmpty()) {
            Node current = open.poll();
            if (current.state.satisfies(goal)) {
                return new SearchOutcome(reconstruct(current), current.cost);
            }
            for (GoapAction action : actions) {
                if (!action.canRun(current.state)) continue;
                WorldState next = action.applyEffects(current.state);
                double actionCost = action.getCost(current.state);
                if (!(actionCost >= 0)) {
                    throw new IllegalStateException("action '"
                            + action.getName() + "' returned invalid cost "
                            + actionCost + " (costs must be >= 0 and not NaN)");
                }
                double cost = current.cost + actionCost;
                if (cost > maxCost) continue;
                if (cost < best.getOrDefault(next, Double.MAX_VALUE)) {
                    best.put(next, cost);
                    open.add(new Node(next, current, action, cost));
                }
            }
        }
        return null;
    }

    private List<GoapAction> reconstruct(Node goal) {
        List<GoapAction> plan = new ArrayList<>();
        for (Node node = goal; node.action != null; node = node.parent) {
            plan.add(node.action);
        }
        Collections.reverse(plan);
        return plan;
    }

    private static final class SearchOutcome {
        final List<GoapAction> actions;
        final double cost;

        SearchOutcome(List<GoapAction> actions, double cost) {
            this.actions = actions;
            this.cost = cost;
        }
    }

    private static final class Node {
        final WorldState state;
        final Node parent;
        final GoapAction action;
        final double cost;

        Node(WorldState state, Node parent, GoapAction action, double cost) {
            this.state = state;
            this.parent = parent;
            this.action = action;
            this.cost = cost;
        }
    }
}
