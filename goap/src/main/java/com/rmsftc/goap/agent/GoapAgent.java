package com.rmsftc.goap.agent;

import com.rmsftc.goap.core.GoapAction;
import com.rmsftc.goap.core.WorldState;
import com.rmsftc.goap.planner.AStarPlanner;
import com.rmsftc.goap.planner.IPlanner;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * Runs GOAP: senses the world, plans to the goal, executes the plan one
 * action at a time, and replans when the world stops matching the plan.
 *
 * <pre>
 * GoapAgent agent = new GoapAgent(this::senseWorld, goal, actions);
 * // each loop:
 * agent.tick();
 * </pre>
 */
public final class GoapAgent {
    private final Supplier<WorldState> sense;
    private final WorldState goal;
    private final List<GoapAction> actions;
    private final IPlanner planner;
    private List<GoapAction> plan = new ArrayList<>();
    private GoapAction current;
    private int replans;

    public GoapAgent(Supplier<WorldState> sense, WorldState goal,
                     List<GoapAction> actions) {
        this(sense, goal, actions, new AStarPlanner());
    }

    public GoapAgent(Supplier<WorldState> sense, WorldState goal,
                     List<GoapAction> actions, IPlanner planner) {
        this.sense = sense;
        this.goal = goal;
        this.actions = actions;
        this.planner = planner;
    }

    /** One tick: plan if needed, run the current action, advance when done. */
    public void tick() {
        WorldState world = sense.get();
        if (world.satisfies(goal)) {
            stopCurrent(true);
            plan.clear();
            return;
        }
        if (current == null) {
            plan = planner.plan(world, goal, actions);
            replans++;
            if (!plan.isEmpty()) {
                current = plan.remove(0);
                current.perform();
            }
            return;
        }
        if (!current.canRun(world) && !current.isDone()) {
            // World diverged from the plan: abort and replan next tick.
            stopCurrent(false);
            plan.clear();
            return;
        }
        if (current.isDone()) {
            stopCurrent(true);
        }
    }

    private void stopCurrent(boolean finished) {
        if (current != null) {
            current.end(finished);
            current = null;
        }
    }

    public boolean goalReached() {
        return sense.get().satisfies(goal);
    }

    public GoapAction currentAction() {
        return current;
    }

    public List<GoapAction> currentPlan() {
        return new ArrayList<>(plan);
    }

    public int replans() {
        return replans;
    }
}
