package com.rmsftc.goap;

import com.rmsftc.goap.agent.GoapGoal;
import com.rmsftc.goap.core.Fact;
import com.rmsftc.goap.core.GoapAction;
import com.rmsftc.goap.core.WorldState;
import com.rmsftc.goap.planner.AStarPlanner;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GoapPlannerTest {
    static final Fact<Boolean> HAS = Fact.of(false);
    static final Fact<Boolean> AT_SPEED = Fact.of(false);
    static final Fact<Integer> SCORED = Fact.of(0);
    static final Fact<Double> DISTANCE = Fact.of(0.0);

    private static List<String> names(List<GoapAction> plan) {
        return plan.stream().map(GoapAction::getName).collect(Collectors.toList());
    }

    @Test
    void cheapestPlanWins() {
        List<GoapAction> actions = Arrays.asList(
                GoapAction.named("slowCollect").effect(HAS, true).cost(10).build(),
                GoapAction.named("fastCollect").effect(HAS, true).cost(2).build(),
                GoapAction.named("shoot").requires(HAS, true)
                        .effect(SCORED, 1).cost(1).build());
        List<GoapAction> plan = new AStarPlanner().plan(
                WorldState.empty(), WorldState.empty().with(SCORED, 1), actions);
        assertEquals(Arrays.asList("fastCollect", "shoot"), names(plan));
    }

    @Test
    void multiStepPlanInOrder() {
        List<GoapAction> actions = Arrays.asList(
                GoapAction.named("shoot").requires(HAS, true).requires(AT_SPEED, true)
                        .effect(SCORED, 1).cost(1).build(),
                GoapAction.named("spinUp").effect(AT_SPEED, true).cost(1).build(),
                GoapAction.named("collect").effect(HAS, true).cost(1).build());
        List<GoapAction> plan = new AStarPlanner().plan(
                WorldState.empty(), WorldState.empty().with(SCORED, 1), actions);
        assertEquals(3, plan.size());
        assertEquals("shoot", plan.get(2).getName());
    }

    @Test
    void alreadySatisfiedAndUnreachableAreEmpty() {
        AStarPlanner planner = new AStarPlanner();
        WorldState goal = WorldState.empty().with(SCORED, 1);
        assertTrue(planner.plan(
                WorldState.empty().with(SCORED, 1), goal,
                Collections.emptyList()).isEmpty());
        assertTrue(planner.plan(
                WorldState.empty(), goal, Collections.emptyList()).isEmpty());
        // action exists but its precondition can never hold
        List<GoapAction> actions = Collections.singletonList(
                GoapAction.named("shoot").requires(HAS, true)
                        .effect(SCORED, 1).build());
        assertTrue(planner.plan(WorldState.empty(), goal, actions).isEmpty());
    }

    @Test
    void maxCostRejectsExpensivePlanAndAllowsBoundary() {
        List<GoapAction> actions = Arrays.asList(
                GoapAction.named("collect").effect(HAS, true).cost(3).build(),
                GoapAction.named("shoot").requires(HAS, true)
                        .effect(SCORED, 1).cost(2).build());
        AStarPlanner planner = new AStarPlanner();
        WorldState goal = WorldState.empty().with(SCORED, 1);
        assertTrue(planner.plan(WorldState.empty(), goal, actions, 4).isEmpty());
        assertEquals(2, planner.plan(WorldState.empty(), goal, actions, 5).size());
        assertEquals(2, planner.plan(WorldState.empty(), goal, actions, 100).size());
    }

    @Test
    void dynamicCostReadsWorldState() {
        GoapAction drive = GoapAction.named("drive").effect(HAS, true)
                .cost(state -> state.get(DISTANCE)).build();
        GoapAction teleport = GoapAction.named("teleport").effect(HAS, true)
                .cost(5).build();
        List<GoapAction> actions = Arrays.asList(drive, teleport);
        WorldState goal = WorldState.empty().with(HAS, true);
        AStarPlanner planner = new AStarPlanner();
        assertEquals(Arrays.asList("drive"), names(planner.plan(
                WorldState.empty().with(DISTANCE, 2.0), goal, actions)));
        assertEquals(Arrays.asList("teleport"), names(planner.plan(
                WorldState.empty().with(DISTANCE, 9.0), goal, actions)));
        assertEquals(2.0, drive.getCost(WorldState.empty().with(DISTANCE, 2.0)));
    }

    @Test
    void negativeAndNanCostsRejected() {
        assertThrows(IllegalArgumentException.class,
                () -> GoapAction.named("bad").cost(-1));
        assertThrows(IllegalArgumentException.class,
                () -> GoapAction.named("bad").cost(Double.NaN));
        GoapAction dynamicBad = GoapAction.named("dynamicBad")
                .effect(HAS, true).cost(state -> -2).build();
        assertThrows(IllegalStateException.class,
                () -> dynamicBad.getCost(WorldState.empty()));
        assertThrows(IllegalStateException.class, () -> new AStarPlanner().plan(
                WorldState.empty(), WorldState.empty().with(HAS, true),
                Collections.singletonList(dynamicBad)));
        GoapAction nanBad = GoapAction.named("nanBad")
                .effect(HAS, true).cost(state -> Double.NaN).build();
        assertThrows(IllegalStateException.class, () -> new AStarPlanner().plan(
                WorldState.empty(), WorldState.empty().with(HAS, true),
                Collections.singletonList(nanBad)));
    }

    @Test
    void zeroCostAllowedAndInfiniteCostAvoided() {
        List<GoapAction> actions = Arrays.asList(
                GoapAction.named("never").effect(HAS, true)
                        .cost(Double.POSITIVE_INFINITY).build(),
                GoapAction.named("free").effect(HAS, true).cost(0).build());
        List<GoapAction> plan = new AStarPlanner().plan(WorldState.empty(),
                WorldState.empty().with(HAS, true), actions);
        assertEquals(Arrays.asList("free"), names(plan));
    }

    @Test
    void invalidMaxCostRejected() {
        assertThrows(IllegalArgumentException.class, () -> new AStarPlanner().plan(
                WorldState.empty(), WorldState.empty().with(HAS, true),
                Collections.emptyList(), -1));
        assertThrows(IllegalArgumentException.class,
                () -> GoapGoal.named("g", WorldState.empty()).maxCost(-5));
        assertThrows(IllegalArgumentException.class,
                () -> GoapGoal.named("g", WorldState.empty()).maxCost(Double.NaN));
    }

    @Test
    void actionBuilderDefaultsAndAccessors() {
        boolean[] performed = {false};
        boolean[] ended = {false};
        GoapAction action = GoapAction.named("collect")
                .requires(HAS, false).effect(HAS, true)
                .perform(() -> performed[0] = true)
                .doneWhen(() -> performed[0])
                .onEnd(finished -> ended[0] = finished)
                .build();
        assertEquals("collect", action.getName());
        assertEquals("collect", action.toString());
        assertEquals(1.0, action.getCost()); // default cost
        assertTrue(action.canRun(WorldState.empty()));
        assertFalse(action.canRun(WorldState.empty().with(HAS, true)));
        assertTrue(action.applyEffects(WorldState.empty()).get(HAS));
        assertFalse(action.isDone());
        action.perform();
        assertTrue(performed[0]);
        assertTrue(action.isDone());
        action.end(true);
        assertTrue(ended[0]);
    }

    @Test
    void worldStateAndFactUnits() {
        assertEquals(false, HAS.getDefaultValue());
        WorldState empty = WorldState.empty();
        assertEquals(false, empty.get(HAS));
        assertEquals(0, empty.get(SCORED));
        WorldState has = empty.with(HAS, true);
        assertEquals(true, has.get(HAS));
        assertEquals(false, empty.get(HAS)); // immutable
        assertTrue(has.satisfies(WorldState.empty().with(HAS, true)));
        assertFalse(has.satisfies(WorldState.empty().with(HAS, false)));
        assertTrue(has.satisfies(WorldState.empty()));
        assertEquals(has, WorldState.empty().with(HAS, true));
        assertEquals(has.hashCode(), WorldState.empty().with(HAS, true).hashCode());
        has.asMap().clear();
        assertEquals(true, has.get(HAS)); // asMap is a copy
    }

    @Test
    void goalBuilderUnits() {
        boolean[] active = {false};
        GoapGoal goal = GoapGoal.named("score", WorldState.empty().with(SCORED, 1))
                .priority(3).maxCost(30).activeWhen(() -> active[0]).build();
        assertEquals("score", goal.getName());
        assertEquals(3.0, goal.getPriority());
        assertEquals(30.0, goal.getMaxCost());
        assertFalse(goal.isActive());
        active[0] = true;
        assertTrue(goal.isActive());
        assertFalse(goal.isSatisfied(WorldState.empty()));
        assertTrue(goal.isSatisfied(WorldState.empty().with(SCORED, 1)));

        GoapGoal defaults = GoapGoal.named("d", WorldState.empty()).build();
        assertEquals(1.0, defaults.getPriority());
        assertEquals(Double.POSITIVE_INFINITY, defaults.getMaxCost());
        assertTrue(defaults.isActive());
    }
}
