package com.rmsftc.goap.planner;

import com.rmsftc.goap.core.Fact;
import com.rmsftc.goap.core.GoapAction;
import com.rmsftc.goap.core.WorldState;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * The outcome of planning, with the reason when there is no plan.
 * {@link IPlanner#plan} still returns just the action list (empty for
 * "already satisfied" and for "no plan" alike); ask for a
 * {@code PlanResult} via {@link IPlanner#planWithDiagnostics} when you
 * need to tell those apart or explain a failure:
 *
 * <pre>
 * PlanResult result = planner.planWithDiagnostics(start, goal, actions);
 * if (!result.isFound()) {
 *     telemetry.addLine(result.getExplanation());
 *     // "No plan reaches {scored=1} from {}. Missing fact:
 *     //  hasPollen=true — no action produces it. Check action
 *     //  effects: ..."
 * }
 * </pre>
 */
public final class PlanResult {

    public enum Status {
        /** A plan was found; {@link #getActions()} is non-empty. */
        FOUND,
        /** The start state already satisfies the goal; no actions needed. */
        ALREADY_SATISFIED,
        /** No sequence of the given actions reaches the goal. */
        UNREACHABLE,
        /** A plan exists but its cheapest cost exceeds the maxCost cap. */
        OVER_MAX_COST
    }

    private final Status status;
    private final List<GoapAction> actions;
    private final double totalCost;
    private final double cheapestCost;
    private final Map<Fact<?>, Object> missingFacts;
    private final String explanation;

    private PlanResult(Status status, List<GoapAction> actions, double totalCost,
                       double cheapestCost, Map<Fact<?>, Object> missingFacts,
                       String explanation) {
        this.status = status;
        this.actions = Collections.unmodifiableList(new ArrayList<>(actions));
        this.totalCost = totalCost;
        this.cheapestCost = cheapestCost;
        this.missingFacts = Collections.unmodifiableMap(new LinkedHashMap<>(missingFacts));
        this.explanation = explanation;
    }

    // ---- factories (also for custom IPlanner implementations) ----

    public static PlanResult found(List<GoapAction> actions, double totalCost) {
        Objects.requireNonNull(actions, "actions must not be null");
        for (int i = 0; i < actions.size(); i++) {
            Objects.requireNonNull(actions.get(i),
                    "actions[" + i + "] must not be null");
        }
        if (!(totalCost >= 0)) {
            throw new IllegalArgumentException(
                    "totalCost must be >= 0 and not NaN, was " + totalCost);
        }
        StringBuilder names = new StringBuilder();
        for (GoapAction action : actions) {
            if (names.length() > 0) names.append(", ");
            names.append(action.getName());
        }
        return new PlanResult(Status.FOUND, actions, totalCost, totalCost,
                Collections.<Fact<?>, Object>emptyMap(),
                "Plan of " + actions.size() + " action(s) (" + names
                        + "), total cost " + totalCost + ".");
    }

    public static PlanResult alreadySatisfied(WorldState start, WorldState goal) {
        Objects.requireNonNull(start, "start state must not be null");
        Objects.requireNonNull(goal, "goal state must not be null");
        return new PlanResult(Status.ALREADY_SATISFIED,
                Collections.<GoapAction>emptyList(), 0, 0,
                Collections.<Fact<?>, Object>emptyMap(),
                "Goal " + goal + " already satisfied by " + start
                        + "; no actions needed.");
    }

    /**
     * Unreachable, with the explanation worked out from the actions'
     * declared effects: facts that are required (by the goal or by an
     * action's preconditions) but that no action produces are named as
     * missing, with the fix to check.
     */
    public static PlanResult unreachable(WorldState start, WorldState goal,
                                         List<GoapAction> actions) {
        Objects.requireNonNull(start, "start state must not be null");
        Objects.requireNonNull(goal, "goal state must not be null");
        Objects.requireNonNull(actions, "actions must not be null");
        Map<Fact<?>, Object> missing = missingFacts(start, goal, actions);
        Map<Fact<?>, Object> unsatisfied = start.unsatisfiedFacts(goal);
        StringBuilder out = new StringBuilder()
                .append("No plan reaches ").append(goal)
                .append(" from ").append(start).append(". ");
        if (!missing.isEmpty()) {
            out.append("Missing fact").append(missing.size() == 1 ? "" : "s")
                    .append(": ").append(formatFacts(missing))
                    .append(" — no action produces ")
                    .append(missing.size() == 1 ? "it" : "them")
                    .append(". Check action effects: add .effectTrue(fact) or "
                            + ".effect(fact, value) to the action that should "
                            + "make it true, sense it into the start state, "
                            + "or remove the requirement.");
        } else {
            out.append("Every required fact has a producer, but their "
                    + "preconditions could not be met in any order (a cycle "
                    + "or conflicting values). Unsatisfied goal facts: ")
                    .append(formatFacts(unsatisfied))
                    .append(". Check the requires(...) preconditions of the "
                            + "actions that produce them.");
        }
        return new PlanResult(Status.UNREACHABLE,
                Collections.<GoapAction>emptyList(),
                Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY,
                missing.isEmpty() ? unsatisfied : missing,
                out.toString());
    }

    public static PlanResult overMaxCost(WorldState start, WorldState goal,
                                         double cheapestCost, double maxCost) {
        Objects.requireNonNull(start, "start state must not be null");
        Objects.requireNonNull(goal, "goal state must not be null");
        if (!(cheapestCost >= 0) || Double.isInfinite(cheapestCost)) {
            throw new IllegalArgumentException(
                    "cheapestCost must be a finite number >= 0, was " + cheapestCost);
        }
        if (!(maxCost >= 0)) {
            throw new IllegalArgumentException(
                    "maxCost must be >= 0 and not NaN, was " + maxCost);
        }
        return new PlanResult(Status.OVER_MAX_COST,
                Collections.<GoapAction>emptyList(),
                Double.POSITIVE_INFINITY, cheapestCost,
                start.unsatisfiedFacts(goal),
                "Cheapest plan to " + goal + " from " + start + " costs "
                        + cheapestCost + ", over maxCost " + maxCost
                        + ". Raise maxCost, lower action costs, or add a "
                        + "cheaper action.");
    }

    /**
     * Facts required by the goal or by some action's preconditions
     * that neither hold in {@code start} nor are declared as an effect
     * (with the required value) by any action. These are the facts a
     * plan can never obtain — usually a forgotten {@code effect}.
     */
    public static Map<Fact<?>, Object> missingFacts(WorldState start, WorldState goal,
                                                    List<GoapAction> actions) {
        Objects.requireNonNull(start, "start state must not be null");
        Objects.requireNonNull(goal, "goal state must not be null");
        Objects.requireNonNull(actions, "actions must not be null");
        Map<Fact<?>, Object> required = new LinkedHashMap<>();
        required.putAll(goal.asMap());
        for (GoapAction action : actions) {
            Objects.requireNonNull(action, "actions must not contain null");
            required.putAll(action.getPreconditions().asMap());
        }
        Map<Fact<?>, Object> missing = new LinkedHashMap<>();
        for (Map.Entry<Fact<?>, Object> entry : required.entrySet()) {
            Fact<?> fact = entry.getKey();
            Object wanted = entry.getValue();
            if (Objects.equals(start.get(fact), wanted)) continue;
            boolean produced = false;
            for (GoapAction action : actions) {
                if (Objects.equals(action.getDeclaredEffects().get(fact), wanted)) {
                    produced = true;
                    break;
                }
            }
            if (!produced) {
                missing.put(fact, wanted);
            }
        }
        return missing;
    }

    static String formatFacts(Map<Fact<?>, Object> facts) {
        List<Map.Entry<Fact<?>, Object>> entries =
                new ArrayList<>(facts.entrySet());
        entries.sort((a, b) -> String.valueOf(a.getKey())
                .compareTo(String.valueOf(b.getKey())));
        StringBuilder out = new StringBuilder();
        for (Map.Entry<Fact<?>, Object> entry : entries) {
            if (out.length() > 0) out.append(", ");
            out.append(entry.getKey()).append('=').append(entry.getValue());
        }
        return out.toString();
    }

    // ---- accessors ----

    public Status getStatus() {
        return status;
    }

    /** True only for {@link Status#FOUND}. */
    public boolean isFound() {
        return status == Status.FOUND;
    }

    public boolean isAlreadySatisfied() {
        return status == Status.ALREADY_SATISFIED;
    }

    public boolean isUnreachable() {
        return status == Status.UNREACHABLE;
    }

    public boolean isOverMaxCost() {
        return status == Status.OVER_MAX_COST;
    }

    /**
     * The plan, cheapest first action first. Empty unless
     * {@link Status#FOUND} (in particular, an over-max-cost plan is
     * not handed back to execute by accident).
     */
    public List<GoapAction> getActions() {
        return actions;
    }

    /** Cost of {@link #getActions()}; 0 if already satisfied, Infinity if no plan. */
    public double getTotalCost() {
        return totalCost;
    }

    /**
     * Cheapest plan cost ignoring any maxCost cap: the plan cost when
     * found, the too-expensive cost for {@link Status#OVER_MAX_COST},
     * Infinity when unreachable.
     */
    public double getCheapestCost() {
        return cheapestCost;
    }

    /**
     * For {@link Status#UNREACHABLE}: the facts no action produces
     * (or, if every fact has a producer, the unsatisfied goal facts).
     * For {@link Status#OVER_MAX_COST}: the unsatisfied goal facts.
     * Empty when a plan was found or already satisfied.
     */
    public Map<Fact<?>, Object> getMissingFacts() {
        return missingFacts;
    }

    /** One-paragraph human explanation, safe to log or show on telemetry. */
    public String getExplanation() {
        return explanation;
    }

    @Override
    public String toString() {
        return "PlanResult(" + status + ", actions=" + actions
                + ", totalCost=" + totalCost + ")";
    }
}
