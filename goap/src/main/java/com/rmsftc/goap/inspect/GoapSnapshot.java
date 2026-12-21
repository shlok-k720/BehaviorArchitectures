package com.rmsftc.goap.inspect;

import com.rmsftc.goap.agent.GoapAgent;
import com.rmsftc.goap.agent.GoapAgentImpl;
import com.rmsftc.goap.agent.GoapGoal;
import com.rmsftc.goap.core.Fact;
import com.rmsftc.goap.core.GoapAction;
import com.rmsftc.goap.core.WorldState;
import com.rmsftc.goap.planner.PlanResult;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/**
 * A GOAP agent at one moment: the active goal, the current plan (action
 * names and costs, current action marked), how often it has replanned,
 * and — for {@link GoapAgentImpl} — why the last plan attempt ended the
 * way it did. Get one with {@code agent.snapshot()}
 * ({@link GoapAgent#snapshot()}). Plain copy: reading it never ticks,
 * senses, or replans.
 *
 * <p>The world facts shown are as sensed on the agent's most recent
 * tick: a snapshot never senses on its own (sensing can read hardware,
 * and {@code GoapAgentImpl.goalReached()} senses fresh — the snapshot
 * uses the last tick's result instead). For a custom {@link GoapAgent}
 * the snapshot does call {@code goalReached()}; keep that method cheap
 * and side-effect free if you snapshot from a dashboard thread.
 */
public final class GoapSnapshot {

    /** One fact and the value a goal or plan wants for it. */
    public static final class FactSnapshot {
        private final String fact;
        private final String value;

        public FactSnapshot(String fact, String value) {
            this.fact = fact;
            this.value = value;
        }

        public String getFact() {
            return fact;
        }

        public String getValue() {
            return value;
        }

        @Override
        public String toString() {
            return fact + "=" + value;
        }
    }

    /** One planned action. */
    public static final class ActionSnapshot {
        private final String name;
        private final double cost;
        private final boolean current;

        public ActionSnapshot(String name, double cost, boolean current) {
            this.name = name;
            this.cost = cost;
            this.current = current;
        }

        public String getName() {
            return name;
        }

        /** Declared cost (the cost function at its default state). */
        public double getCost() {
            return cost;
        }

        /** True for the action executing right now. */
        public boolean isCurrent() {
            return current;
        }

        @Override
        public String toString() {
            return (current ? "* " : "  ") + name + " (cost " + cost + ")";
        }
    }

    private final String goalName;
    private final double goalPriority;
    private final List<FactSnapshot> goalFacts;
    private final boolean goalReached;
    private final String currentAction;
    private final List<ActionSnapshot> plan;
    private final int replans;
    private final String planStatus;
    private final String planExplanation;
    private final double planTotalCost;
    private final List<FactSnapshot> missingFacts;
    private final int ticksUntilReplan;
    private final List<FactSnapshot> worldFacts;

    public GoapSnapshot(String goalName, double goalPriority, List<FactSnapshot> goalFacts,
                        boolean goalReached, String currentAction, List<ActionSnapshot> plan,
                        int replans, String planStatus, String planExplanation,
                        double planTotalCost, List<FactSnapshot> missingFacts,
                        int ticksUntilReplan, List<FactSnapshot> worldFacts) {
        this.goalName = goalName;
        this.goalPriority = goalPriority;
        this.goalFacts = freeze(goalFacts);
        this.goalReached = goalReached;
        this.currentAction = currentAction;
        this.plan = freeze(plan);
        this.replans = replans;
        this.planStatus = planStatus;
        this.planExplanation = planExplanation;
        this.planTotalCost = planTotalCost;
        this.missingFacts = freeze(missingFacts);
        this.ticksUntilReplan = ticksUntilReplan;
        this.worldFacts = freeze(worldFacts);
    }

    private static <T> List<T> freeze(List<T> list) {
        return Collections.unmodifiableList(new ArrayList<>(list));
    }

    /** Snapshot of any agent, from the {@link GoapAgent} interface alone. */
    public static GoapSnapshot of(GoapAgent agent) {
        GoapGoal goal = agent.activeGoal();
        GoapAction current = agent.currentAction();
        List<ActionSnapshot> plan = new ArrayList<>();
        // currentPlan() is the steps after the current one; the snapshot
        // shows the whole remaining plan, current action first and marked.
        if (current != null && !agent.currentPlan().contains(current)) {
            plan.add(new ActionSnapshot(current.getName(), safeCost(current), true));
        }
        for (GoapAction action : agent.currentPlan()) {
            plan.add(new ActionSnapshot(action.getName(), safeCost(action),
                    action == current));
        }
        String status = null;
        String explanation = null;
        double totalCost = Double.NaN;
        List<FactSnapshot> missing = Collections.emptyList();
        int ticksUntilReplan = -1;
        boolean goalReached;
        List<FactSnapshot> worldFacts = Collections.emptyList();
        if (agent instanceof GoapAgentImpl) {
            // Never sense from a snapshot: use the last tick's results.
            goalReached = ((GoapAgentImpl) agent).lastGoalReached();
            WorldState world = ((GoapAgentImpl) agent).lastWorldState();
            if (world != null) {
                worldFacts = facts(world);
            }
        } else {
            goalReached = agent.goalReached();
        }
        if (agent instanceof GoapAgentImpl) {
            GoapAgentImpl impl = (GoapAgentImpl) agent;
            PlanResult last = impl.lastPlanResult();
            if (last != null) {
                status = last.getStatus().name();
                explanation = last.getExplanation();
                totalCost = last.getTotalCost();
                missing = facts(last.getMissingFacts());
            }
            ticksUntilReplan = impl.ticksUntilReplan();
        }
        return new GoapSnapshot(
                goal == null ? null : goal.getName(),
                goal == null ? Double.NaN : goal.getPriority(),
                goal == null ? Collections.<FactSnapshot>emptyList() : facts(goal.getState()),
                goalReached,
                current == null ? null : current.getName(),
                plan,
                agent.replans(),
                status, explanation, totalCost, missing, ticksUntilReplan, worldFacts);
    }

    private static double safeCost(GoapAction action) {
        try {
            return action.getCost();
        } catch (Throwable t) {
            return Double.NaN;
        }
    }

    private static List<FactSnapshot> facts(WorldState state) {
        return facts(state.asMap());
    }

    private static List<FactSnapshot> facts(Map<Fact<?>, Object> map) {
        List<FactSnapshot> out = new ArrayList<>();
        for (Map.Entry<Fact<?>, Object> entry : map.entrySet()) {
            out.add(new FactSnapshot(String.valueOf(entry.getKey()),
                    String.valueOf(entry.getValue())));
        }
        out.sort(Comparator.comparing(FactSnapshot::getFact));
        return out;
    }

    /** Active goal name, or null before the first tick picks one. */
    public String getGoalName() {
        return goalName;
    }

    public double getGoalPriority() {
        return goalPriority;
    }

    /** Facts the active goal wants, sorted by fact name. */
    public List<FactSnapshot> getGoalFacts() {
        return goalFacts;
    }

    public boolean isGoalReached() {
        return goalReached;
    }

    /** Action executing now, or null between actions / with no plan. */
    public String getCurrentAction() {
        return currentAction;
    }

    /** Remaining plan in execution order; the current action is marked. */
    public List<ActionSnapshot> getPlan() {
        return plan;
    }

    /** How many times the agent has (re)planned. */
    public int getReplans() {
        return replans;
    }

    /**
     * Last planner outcome ({@code FOUND}, {@code ALREADY_SATISFIED},
     * {@code UNREACHABLE}, {@code OVER_MAX_COST}), or null when unknown
     * (custom agent, or no plan attempt yet).
     */
    public String getPlanStatus() {
        return planStatus;
    }

    /** The planner's plain-words explanation of the last attempt, or null. */
    public String getPlanExplanation() {
        return planExplanation;
    }

    /** Total cost of the last found plan; NaN when there is none. */
    public double getPlanTotalCost() {
        return planTotalCost;
    }

    /** Facts no action sequence could satisfy, when the goal was unreachable. */
    public List<FactSnapshot> getMissingFacts() {
        return missingFacts;
    }

    /** Ticks until the agent retries planning after a failure; -1 if unknown. */
    public int getTicksUntilReplan() {
        return ticksUntilReplan;
    }

    /**
     * World facts as sensed on the most recent tick, sorted by fact
     * name. Empty before the first tick, and for custom agents (which
     * do not expose their sensed world).
     */
    public List<FactSnapshot> getWorldFacts() {
        return worldFacts;
    }

    @Override
    public String toString() {
        return "Goap[goal=" + goalName + ", current=" + currentAction
                + ", plan=" + plan + ", replans=" + replans + "]";
    }
}
