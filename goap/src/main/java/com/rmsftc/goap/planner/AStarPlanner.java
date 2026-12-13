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
        Objects.requireNonNull(start, "start");
        Objects.requireNonNull(goal, "goal");
        Objects.requireNonNull(actions, "actions");
        if (!(maxCost >= 0)) {
            throw new IllegalArgumentException(
                    "maxCost must be >= 0, was " + maxCost);
        }
        if (start.satisfies(goal)) {
            return Collections.emptyList();
        }
        PriorityQueue<Node> open = new PriorityQueue<>(
                Comparator.comparingDouble(node -> node.cost));
        Map<WorldState, Double> best = new HashMap<>();
        open.add(new Node(start, null, null, 0));
        best.put(start, 0.0);
        while (!open.isEmpty()) {
            Node current = open.poll();
            if (current.state.satisfies(goal)) {
                return reconstruct(current);
            }
            for (GoapAction action : actions) {
                if (!action.canRun(current.state)) continue;
                WorldState next = action.applyEffects(current.state);
                double actionCost = action.getCost(current.state);
                if (!(actionCost >= 0)) {
                    throw new IllegalStateException("action '"
                            + action.getName() + "' returned invalid cost "
                            + actionCost + " (costs must be >= 0)");
                }
                double cost = current.cost + actionCost;
                if (cost > maxCost) continue;
                if (cost < best.getOrDefault(next, Double.MAX_VALUE)) {
                    best.put(next, cost);
                    open.add(new Node(next, current, action, cost));
                }
            }
        }
        return Collections.emptyList();
    }

    private List<GoapAction> reconstruct(Node goal) {
        List<GoapAction> plan = new ArrayList<>();
        for (Node node = goal; node.action != null; node = node.parent) {
            plan.add(node.action);
        }
        Collections.reverse(plan);
        return plan;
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
