package com.rmsftc.goap.agent;

import com.rmsftc.utils.logger.Logger;
import com.rmsftc.goap.logging.LogType;
import com.rmsftc.goap.core.GoapAction;
import com.rmsftc.goap.core.WorldState;
import com.rmsftc.goap.logging.Fault;
import com.rmsftc.goap.logging.Faults;
import com.rmsftc.goap.planner.AStarPlanner;
import com.rmsftc.goap.planner.Planner;
import com.rmsftc.goap.planner.PlanResult;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.function.Supplier;

/**
 * Runs GOAP: senses the world, plans to the goal, executes the plan one
 * action at a time, and replans when the world stops matching the plan.
 *
 * <pre>
 * GoapAgent agent = new GoapAgentImpl(this::senseWorld, goal, actions);
 * // each loop:
 * agent.tick();
 * </pre>
 *
 * <p>The plan is kept and executed to the end: when an action finishes,
 * the next planned action starts (same tick) as long as its
 * preconditions hold in the sensed world — the agent does not throw the
 * plan away and replan after every action. It replans only when the
 * goal changes, when the running action's preconditions stop holding
 * before it is done (the world diverged), or when the next planned
 * action's preconditions do not hold.
 *
 * <p>Reaching the active goal ends its current action naturally, even
 * when another goal is selected immediately. Deactivating or preempting
 * an unsatisfied goal aborts its action instead.
 *
 * <p>If no plan exists (goal unreachable, or every plan costs more than
 * the goal's maxCost), the agent backs off instead of replanning every
 * tick: it waits {@link #INITIAL_NO_PLAN_BACKOFF_TICKS} ticks, then
 * doubles the wait up to {@link #MAX_NO_PLAN_BACKOFF_TICKS}, and logs
 * the no-plan state once per backoff streak rather than every tick.
 * A successful plan or a goal change resets the backoff.
 */
public final class GoapAgentImpl implements GoapAgent {
    /** Ticks to wait before retrying after the first no-plan result. */
    public static final int INITIAL_NO_PLAN_BACKOFF_TICKS = 5;
    /** Longest wait between no-plan retries. */
    public static final int MAX_NO_PLAN_BACKOFF_TICKS = 60;

    private final Supplier<WorldState> sense;
    private final List<GoapGoal> goals;
    private GoapGoal activeGoal;
    private final List<GoapAction> actions;
    private final Planner planner;
    private List<GoapAction> plan = new ArrayList<>();
    private GoapAction current;
    private int replans;
    private int ticksUntilReplan;
    private PlanResult lastPlanResult;
    private int noPlanStreak;
    private boolean noPlanLogged;
    /** World as sensed on the most recent tick; null before the first. */
    private WorldState lastWorldState;
    /** Whether the most recent tick found no unsatisfied active goal. */
    private boolean lastGoalReached;

    public GoapAgentImpl(Supplier<WorldState> sense, WorldState goal,
                     List<GoapAction> actions) {
        this(sense, Collections.singletonList(
                GoapGoal.named("goal", goal).build()), actions, new AStarPlanner());
    }

    /** Multi-goal: highest-priority active, unsatisfied goal wins each tick. */
    public GoapAgentImpl(Supplier<WorldState> sense, List<GoapGoal> goals,
                     List<GoapAction> actions) {
        this(sense, goals, actions, new AStarPlanner());
    }

    public GoapAgentImpl(Supplier<WorldState> sense, List<GoapGoal> goals,
                     List<GoapAction> actions, Planner planner) {
        this.sense = Objects.requireNonNull(sense,
                "sense supplier must not be null");
        this.goals = Objects.requireNonNull(goals,
                "goals must not be null; pass at least one GoapGoal");
        this.actions = Objects.requireNonNull(actions,
                "actions must not be null; pass the actions the agent may use");
        this.planner = Objects.requireNonNull(planner,
                "planner must not be null; use new AStarPlanner() for the default");
        for (int i = 0; i < goals.size(); i++) {
            Objects.requireNonNull(goals.get(i), "goals[" + i + "] must not be null");
        }
        for (int i = 0; i < actions.size(); i++) {
            Objects.requireNonNull(actions.get(i), "actions[" + i + "] must not be null");
        }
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

    /**
     * One tick: start/advance the current plan, replan only when the
     * plan no longer fits the world, and back off when there is no plan.
     */
    public void tick() {
        try {
            tickOnce();
        } catch (RuntimeException e) {
            Logger.error(LogType.GOAP, "goap", "tick threw"
                    + (activeGoal != null
                            ? " for goal " + activeGoal.getName() : "")
                    + (current != null
                            ? ", action " + current.getName() : "")
                    + ": " + e);
            throw e;
        }
    }

    private void tickOnce() {
        WorldState world = sense.get();
        lastWorldState = world;
        GoapGoal selected = selectGoal(world);
        lastGoalReached = selected == null;
        if (selected == null) {
            boolean goalReached = activeGoal != null && activeGoal.isSatisfied(world);
            stopCurrent(goalReached, goalReached ? "goal reached" : "no goal selected");
            plan.clear();
            if (activeGoal != null) {
                Logger.info(LogType.GOAP, "goap", "goal " + activeGoal.getName()
                        + " reached");
            }
            activeGoal = null;
            resetBackoff();
            return;
        }
        if (selected != activeGoal) {
            Logger.info(LogType.GOAP, "goap", activeGoal == null
                    ? "goal " + selected.getName() + " selected"
                    : "goal changed " + activeGoal.getName() + " -> "
                            + selected.getName());
            boolean goalReached = activeGoal != null && activeGoal.isSatisfied(world);
            stopCurrent(goalReached, goalReached ? "goal reached" : "goal changed");
            plan.clear();
            activeGoal = selected;
            resetBackoff();
        }
        if (current != null) {
            if (current.isDone()) {
                stopCurrent(true, "done");
                // Fall through: start the next planned action below.
            } else if (!current.canRun(world)) {
                // World diverged from the plan: abort, replan next tick.
                // (doneWhen should fire when the action's effects land;
                // a precondition the action itself falsifies, checked
                // before done, reads as divergence.)
                stopCurrent(false, "preconditions lost, replanning");
                plan.clear();
                return;
            } else {
                return; // Still running; keep executing the plan.
            }
        }
        if (!plan.isEmpty()) {
            GoapAction next = plan.get(0);
            if (next.canRun(world)) {
                plan.remove(0);
                startAction(next);
                return;
            }
            // Next step no longer fits the world: discard and replan now.
            Logger.warn(LogType.GOAP, "goap", "plan discarded: next action "
                    + next.getName() + " cannot run in the sensed world");
            plan.clear();
        }
        if (ticksUntilReplan > 0) {
            ticksUntilReplan--;
            return;
        }
        lastPlanResult = planner.planWithDiagnostics(
                world, activeGoal.getState(), actions, activeGoal.getMaxCost());
        plan = new ArrayList<>(lastPlanResult.getActions());
        replans++;
        if (plan.isEmpty()) {
            // Goal is unsatisfied, so empty means no plan (unreachable
            // or over maxCost). Back off; log once per streak. The
            // fault raises per planning attempt (the backoff throttles
            // attempts), so its count is attempts, not ticks.
            Faults.raise(Fault.NO_PLAN, "no plan for goal "
                    + activeGoal.getName() + ": "
                    + lastPlanResult.getExplanation());
            noPlanStreak++;
            ticksUntilReplan = Math.min(MAX_NO_PLAN_BACKOFF_TICKS,
                    INITIAL_NO_PLAN_BACKOFF_TICKS << Math.min(noPlanStreak - 1, 4));
            if (!noPlanLogged) {
                noPlanLogged = true;
                Logger.warn(LogType.GOAP, "goap", "no plan for goal " + activeGoal.getName()
                        + ": " + lastPlanResult.getExplanation()
                        + " Backing off.");
            }
            return;
        }
        resetBackoff();
        Logger.info(LogType.GOAP, "goap", "goal " + activeGoal.getName() + " plan " + plan);
        startAction(plan.remove(0));
    }

    private void startAction(GoapAction action) {
        current = action;
        Logger.info(LogType.GOAP, "goap", "action " + action.getName() + " started"
                + (plan.isEmpty() ? "" : ", " + plan.size()
                        + " step(s) after it"));
        current.perform();
    }

    private void resetBackoff() {
        // Successful plan, goal change, or goal reached: recovered.
        Faults.clear(Fault.NO_PLAN);
        ticksUntilReplan = 0;
        noPlanStreak = 0;
        noPlanLogged = false;
    }

    private void stopCurrent(boolean finished, String reason) {
        if (current != null) {
            Logger.info(LogType.GOAP, "goap", "action " + current.getName()
                    + (finished ? " finished" : " aborted")
                    + " (" + reason + ")");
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

    /** Planned actions still to run after the current one. */
    public List<GoapAction> currentPlan() {
        return new ArrayList<>(plan);
    }

    /** How many times the planner has run (successful or not). */
    public int replans() {
        return replans;
    }

    /**
     * Diagnostics from the most recent planning attempt (status,
     * missing facts, explanation), or null if the planner has not run
     * yet. When no plan exists, {@code lastPlanResult().getExplanation()}
     * names the missing fact to check.
     */
    public PlanResult lastPlanResult() {
        return lastPlanResult;
    }

    /** Ticks left in no-plan backoff before the planner runs again. */
    /**
     * World as sensed on the most recent tick, or null before the first
     * tick. For inspection: reading this never senses again (unlike
     * {@link #goalReached()}, which senses fresh).
     */
    public WorldState lastWorldState() {
        return lastWorldState;
    }

    /**
     * Whether the most recent tick found every active goal satisfied.
     * False before the first tick. For inspection: reading this never
     * senses again (unlike {@link #goalReached()}).
     */
    public boolean lastGoalReached() {
        return lastGoalReached;
    }

    public int ticksUntilReplan() {
        return ticksUntilReplan;
    }
}
