package com.rmsftc.goap.agent;

import com.rmsftc.goap.core.GoapAction;
import com.rmsftc.goap.core.WorldState;
import com.rmsftc.goap.planner.AStarPlanner;
import com.rmsftc.goap.logging.Log;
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
public final class GoapAgent implements IGoapAgent {
    private final Supplier<WorldState> sense;
    private final List<GoapGoal> goals;
    private GoapGoal activeGoal;
    private final List<GoapAction> actions;
    private final IPlanner planner;
    private List<GoapAction> plan = new ArrayList<>();
    private GoapAction current;
    private int replans;

    public GoapAgent(Supplier<WorldState> sense, WorldState goal,
                     List<GoapAction> actions) {
        this(sense, java.util.Collections.singletonList(
                GoapGoal.named("goal", goal).build()), actions, new AStarPlanner());
    }

    /** Multi-goal: highest-priority active, unsatisfied goal wins each tick. */
    public GoapAgent(Supplier<WorldState> sense, List<GoapGoal> goals,
                     List<GoapAction> actions) {
        this(sense, goals, actions, new AStarPlanner());
    }

    public GoapAgent(Supplier<WorldState> sense, List<GoapGoal> goals,
                     List<GoapAction> actions, IPlanner planner) {
        this.sense = sense;
        this.goals = goals;
        this.actions = actions;
        this.planner = planner;
    }

    private GoapGoal selectGoal(WorldState world) {
        GoapGoal best = null;
        for (GoapGoal goal : goals) {
            if (goal.isActive() && !goal.isSatisfied(world)
                    && (best == null || goal.getPriority() > best.getPriority())) {
                best = goal;
            }
        }
        return best;
    }

    /** One tick: plan if needed, run the current action, advance when done. */
    public void tick() {
        WorldState world = sense.get();
        GoapGoal selected = selectGoal(world);
        if (selected == null) {
            stopCurrent(true);
            plan.clear();
            activeGoal = null;
            return;
        }
        if (selected != activeGoal) {
            stopCurrent(false);
            plan.clear();
            activeGoal = selected;
        }
        if (current == null) {
            plan = planner.plan(world, activeGoal.getState(), actions, activeGoal.getMaxCost());
            replans++;
            Log.log("goap", "goal " + activeGoal.getName() + " plan " + plan);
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
        return selectGoal(sense.get()) == null;
    }

    public GoapGoal activeGoal() {
        return activeGoal;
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
