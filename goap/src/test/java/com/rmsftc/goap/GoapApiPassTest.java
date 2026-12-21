package com.rmsftc.goap;

import com.rmsftc.goap.agent.GoapAgentImpl;
import com.rmsftc.goap.agent.GoapGoal;
import com.rmsftc.goap.core.Fact;
import com.rmsftc.goap.core.GoapAction;
import com.rmsftc.goap.core.WorldState;
import com.rmsftc.goap.planner.AStarPlanner;
import com.rmsftc.goap.planner.Planner;
import com.rmsftc.goap.planner.PlanResult;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * User-API pass: named/interned facts, readable WorldState, builder
 * shortcuts, goal builder setters, PlanResult diagnostics, validation.
 */
class GoapApiPassTest {
    static final Fact<Boolean> HAS_POLLEN = Fact.flag("hasPollen");
    static final Fact<Integer> SCORED = Fact.integer("scored", 0);
    static final Fact<Double> DISTANCE = Fact.number("distanceToGoal", 0.0);

    private static GoapAction collect() {
        return GoapAction.named("collect")
                .requiresFalse(HAS_POLLEN)
                .effectTrue(HAS_POLLEN)
                .cost(3)
                .build();
    }

    private static GoapAction shoot() {
        return GoapAction.named("shoot")
                .requiresTrue(HAS_POLLEN)
                .effect(SCORED, 1)
                .effectFalse(HAS_POLLEN)
                .cost(1)
                .build();
    }

    @Test
    void namedFactsAreInternedByName() {
        assertSame(HAS_POLLEN, Fact.flag("hasPollen"));
        assertSame(HAS_POLLEN, Fact.flag("  hasPollen  "));
        assertSame(HAS_POLLEN, Fact.named("hasPollen", false));
        assertSame(SCORED, Fact.integer("scored", 0));
        assertSame(DISTANCE, Fact.number("distanceToGoal", 0.0));
        assertEquals("hasPollen", HAS_POLLEN.getName());
        assertTrue(HAS_POLLEN.isNamed());
        assertEquals("hasPollen", HAS_POLLEN.toString());
        assertEquals(false, HAS_POLLEN.getDefaultValue());
    }

    @Test
    void namedFactConflictsThrow() {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> Fact.flag("hasPollen", true));
        assertTrue(e.getMessage().contains("hasPollen"), e.getMessage());
        assertThrows(IllegalArgumentException.class,
                () -> Fact.integer("hasPollen", 0));
        assertThrows(IllegalArgumentException.class, () -> Fact.flag("  "));
        assertThrows(IllegalArgumentException.class, () -> Fact.flag(null));
        assertThrows(IllegalArgumentException.class,
                () -> Fact.number("apiPassNaN", Double.NaN));
    }

    @Test
    void unnamedFactsKeepIdentitySemantics() {
        Fact<Boolean> a = Fact.of(false);
        Fact<Boolean> b = Fact.of(false);
        assertNotSame(a, b);
        assertNull(a.getName());
        assertFalse(a.isNamed());
        // distinct facts: setting one does not set the other
        WorldState state = WorldState.empty().with(a, true);
        assertTrue(state.get(a));
        assertFalse(state.get(b));
        assertThrows(IllegalArgumentException.class, () -> Fact.of(null));
    }

    @Test
    void worldStatePrintsNamedFacts() {
        WorldState state = WorldState.empty()
                .with(SCORED, 1)
                .withTrue(HAS_POLLEN);
        assertEquals("{hasPollen=true, scored=1}", state.toString());
        assertEquals("{}", WorldState.empty().toString());
        assertEquals("{hasPollen=false}",
                WorldState.empty().withFalse(HAS_POLLEN).toString());
    }

    @Test
    void worldStateBuilderAndUnsatisfied() {
        WorldState goal = WorldState.builder()
                .set(SCORED, 1)
                .setTrue(HAS_POLLEN)
                .build();
        WorldState start = WorldState.empty().withTrue(HAS_POLLEN);
        assertFalse(start.satisfies(goal));
        assertEquals(Collections.singletonMap(SCORED, 1),
                start.unsatisfiedFacts(goal));
        assertTrue(goal.satisfies(goal));
        assertTrue(goal.unsatisfiedFacts(goal).isEmpty());
        assertEquals(2, goal.size());
        assertTrue(goal.isSet(SCORED));
        assertFalse(start.isSet(SCORED));
        assertThrows(IllegalArgumentException.class,
                () -> WorldState.empty().with(SCORED, null));
        assertThrows(NullPointerException.class,
                () -> WorldState.empty().with(null, 1));
    }

    @Test
    void requiresTrueEffectTruePlan() {
        List<GoapAction> plan = new AStarPlanner().plan(
                WorldState.empty(),
                WorldState.empty().with(SCORED, 1),
                Arrays.asList(collect(), shoot()));
        assertEquals(2, plan.size());
        assertEquals("collect", plan.get(0).getName());
        assertEquals("shoot", plan.get(1).getName());
        // declared effects / preconditions are visible for diagnostics
        assertEquals(Boolean.TRUE, collect().getDeclaredEffects().get(HAS_POLLEN));
        assertEquals(Boolean.TRUE,
                shoot().getPreconditions().get(HAS_POLLEN));
    }

    @Test
    void goalBuilderDirectSetters() {
        GoapGoal goal = GoapGoal.named("score")
                .set(SCORED, 1)
                .setTrue(HAS_POLLEN)
                .priority(2)
                .maxCost(30)
                .build();
        assertEquals(WorldState.empty().with(SCORED, 1).withTrue(HAS_POLLEN),
                goal.getState());
        assertTrue(goal.isSatisfied(goal.getState()));
        assertFalse(goal.isSatisfied(WorldState.empty()));
        // state(...) merges with direct setters instead of replacing
        GoapGoal merged = GoapGoal.named("merged", WorldState.empty().with(SCORED, 1))
                .setTrue(HAS_POLLEN)
                .state(WorldState.empty().with(DISTANCE, 2.5))
                .build();
        assertEquals(3, merged.getState().size());
        assertTrue(goal.toString().contains("score"), goal.toString());
        assertTrue(goal.toString().contains("hasPollen=true"), goal.toString());
    }

    @Test
    void planResultFoundAndAlreadySatisfied() {
        AStarPlanner planner = new AStarPlanner();
        PlanResult found = planner.planWithDiagnostics(
                WorldState.empty(),
                WorldState.empty().with(SCORED, 1),
                Arrays.asList(collect(), shoot()));
        assertEquals(PlanResult.Status.FOUND, found.getStatus());
        assertTrue(found.isFound());
        assertEquals(2, found.getActions().size());
        assertEquals(4.0, found.getTotalCost(), 1e-9);
        assertEquals(4.0, found.getCheapestCost(), 1e-9);
        assertTrue(found.getMissingFacts().isEmpty());
        assertTrue(found.getExplanation().contains("collect"),
                found.getExplanation());

        PlanResult done = planner.planWithDiagnostics(
                WorldState.empty().with(SCORED, 1),
                WorldState.empty().with(SCORED, 1),
                Collections.emptyList());
        assertEquals(PlanResult.Status.ALREADY_SATISFIED, done.getStatus());
        assertTrue(done.isAlreadySatisfied());
        assertTrue(done.getActions().isEmpty());
        assertEquals(0.0, done.getTotalCost(), 1e-9);
    }

    @Test
    void planResultUnreachableNamesMissingFact() {
        AStarPlanner planner = new AStarPlanner();
        // shoot needs hasPollen, but nothing produces it (no collect).
        PlanResult result = planner.planWithDiagnostics(
                WorldState.empty(),
                WorldState.empty().with(SCORED, 1),
                Collections.singletonList(shoot()));
        assertEquals(PlanResult.Status.UNREACHABLE, result.getStatus());
        assertTrue(result.isUnreachable());
        assertTrue(result.getActions().isEmpty());
        assertEquals(Boolean.TRUE, result.getMissingFacts().get(HAS_POLLEN));
        String why = result.getExplanation();
        assertTrue(why.contains("hasPollen=true"), why);
        assertTrue(why.contains("no action produces"), why);
        assertTrue(why.contains("Check action effects"), why);
        // existing plan() API unchanged: empty list
        assertTrue(planner.plan(WorldState.empty(),
                WorldState.empty().with(SCORED, 1),
                Collections.singletonList(shoot())).isEmpty());
    }

    @Test
    void planResultUnreachableGoalFactItself() {
        PlanResult result = new AStarPlanner().planWithDiagnostics(
                WorldState.empty(),
                WorldState.empty().with(SCORED, 1),
                Collections.emptyList());
        assertTrue(result.isUnreachable());
        assertEquals(1, result.getMissingFacts().get(SCORED));
        assertTrue(result.getExplanation().contains("scored=1"),
                result.getExplanation());
    }

    @Test
    void planResultOverMaxCost() {
        AStarPlanner planner = new AStarPlanner();
        PlanResult result = planner.planWithDiagnostics(
                WorldState.empty(),
                WorldState.empty().with(SCORED, 1),
                Arrays.asList(collect(), shoot()), 3.0);
        assertEquals(PlanResult.Status.OVER_MAX_COST, result.getStatus());
        assertTrue(result.isOverMaxCost());
        assertTrue(result.getActions().isEmpty());
        assertEquals(4.0, result.getCheapestCost(), 1e-9);
        assertTrue(result.getExplanation().contains("4.0"),
                result.getExplanation());
        assertTrue(result.getExplanation().contains("maxCost"),
                result.getExplanation());
        // at the boundary it is found again
        assertTrue(planner.planWithDiagnostics(WorldState.empty(),
                WorldState.empty().with(SCORED, 1),
                Arrays.asList(collect(), shoot()), 4.0).isFound());
    }

    @Test
    void customPlannerGetsDiagnosticsByDefault() {
        Planner onlyPlan = (start, goal, actions) ->
                new AStarPlanner().plan(start, goal, actions);
        PlanResult unreachable = onlyPlan.planWithDiagnostics(
                WorldState.empty(),
                WorldState.empty().with(SCORED, 1),
                Collections.singletonList(shoot()));
        assertTrue(unreachable.isUnreachable());
        assertTrue(unreachable.getExplanation().contains("hasPollen=true"),
                unreachable.getExplanation());
        PlanResult found = onlyPlan.planWithDiagnostics(
                WorldState.empty(),
                WorldState.empty().with(SCORED, 1),
                Arrays.asList(collect(), shoot()));
        assertTrue(found.isFound());
        assertEquals(4.0, found.getTotalCost(), 1e-9);
    }

    @Test
    void agentExposesLastPlanResult() {
        GoapGoal goal = GoapGoal.named("score").set(SCORED, 1).build();
        GoapAgentImpl agent = new GoapAgentImpl(WorldState::empty,
                Collections.singletonList(goal),
                Collections.singletonList(shoot()));
        assertNull(agent.lastPlanResult());
        agent.tick();
        assertTrue(agent.lastPlanResult().isUnreachable());
        assertTrue(agent.lastPlanResult().getExplanation()
                .contains("hasPollen=true"));
    }

    @Test
    void validationMessagesNameTheThing() {
        IllegalArgumentException cost = assertThrows(
                IllegalArgumentException.class,
                () -> GoapAction.named("collect").cost(-1));
        assertTrue(cost.getMessage().contains("collect"), cost.getMessage());
        assertTrue(cost.getMessage().contains("-1.0"), cost.getMessage());
        assertThrows(IllegalArgumentException.class,
                () -> GoapAction.named("collect").cost(Double.NaN));
        assertThrows(IllegalArgumentException.class,
                () -> GoapAction.named("  "));
        assertThrows(NullPointerException.class,
                () -> GoapAction.named("collect").requiresTrue(null));
        assertThrows(NullPointerException.class,
                () -> GoapAction.named("collect").perform(null));
        assertThrows(IllegalArgumentException.class,
                () -> GoapAction.named("collect").effect(SCORED, null));

        IllegalArgumentException maxCost = assertThrows(
                IllegalArgumentException.class,
                () -> GoapGoal.named("score").maxCost(-5));
        assertTrue(maxCost.getMessage().contains("score"), maxCost.getMessage());
        assertThrows(IllegalArgumentException.class,
                () -> GoapGoal.named("score").priority(Double.NaN));
        assertThrows(IllegalArgumentException.class, () -> GoapGoal.named(""));
        assertThrows(NullPointerException.class,
                () -> GoapGoal.named("score", null));

        AStarPlanner planner = new AStarPlanner();
        assertThrows(IllegalArgumentException.class, () -> planner
                .planWithDiagnostics(WorldState.empty(), WorldState.empty(),
                        Collections.emptyList(), Double.NaN));
        assertThrows(IllegalArgumentException.class, () -> planner
                .plan(WorldState.empty(), WorldState.empty(),
                        Arrays.asList(collect(), null)));
        assertThrows(NullPointerException.class, () -> planner
                .plan(null, WorldState.empty(), Collections.emptyList()));
    }

    @Test
    void dynamicCostNaNNamesAction() {
        GoapAction bad = GoapAction.named("wobbly")
                .effectTrue(HAS_POLLEN)
                .cost(state -> Double.NaN)
                .build();
        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> new AStarPlanner().plan(WorldState.empty(),
                        WorldState.empty().withTrue(HAS_POLLEN),
                        Collections.singletonList(bad)));
        assertTrue(e.getMessage().contains("wobbly"), e.getMessage());
    }
}
