package com.rmsftc.goap;

import com.rmsftc.goap.agent.GoapAgentImpl;
import com.rmsftc.goap.core.Fact;
import com.rmsftc.goap.core.GoapAction;
import com.rmsftc.goap.core.WorldState;
import com.rmsftc.goap.inspect.GoapSnapshot;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class InspectorSnapshotTest {
    static final Fact<Boolean> HAS = Fact.flag("hasPollen");
    static final Fact<Integer> SCORED = Fact.integer("scored", 0);

    private GoapAgentImpl agent(boolean[] has, int[] scored) {
        List<GoapAction> actions = Arrays.asList(
                GoapAction.named("collect").requires(HAS, false).effect(HAS, true)
                        .cost(3).perform(() -> has[0] = true).build(),
                GoapAction.named("shoot").requires(HAS, true)
                        .effect(HAS, false).effect(SCORED, 1).cost(1)
                        .perform(() -> {
                            has[0] = false;
                            scored[0] = 1;
                        }).build());
        return new GoapAgentImpl(
                () -> WorldState.empty().with(HAS, has[0]).with(SCORED, scored[0]),
                WorldState.empty().with(SCORED, 1), actions);
    }

    @Test
    void beforeFirstTickSnapshotIsEmptyButSafe() {
        GoapSnapshot snap = agent(new boolean[1], new int[1]).snapshot();
        assertNull(snap.getCurrentAction());
        assertTrue(snap.getPlan().isEmpty());
        assertEquals(0, snap.getReplans());
        assertFalse(snap.isGoalReached());
    }

    @Test
    void planGoalAndCurrentActionAreShown() {
        boolean[] has = {false};
        int[] scored = {0};
        GoapAgentImpl agent = agent(has, scored);
        agent.tick();

        GoapSnapshot snap = agent.snapshot();
        assertEquals("goal", snap.getGoalName());
        assertEquals(1, snap.getGoalFacts().size());
        assertEquals("scored", snap.getGoalFacts().get(0).getFact());
        assertEquals("1", snap.getGoalFacts().get(0).getValue());
        assertEquals(2, snap.getPlan().size());
        assertEquals("collect", snap.getPlan().get(0).getName());
        assertEquals(3.0, snap.getPlan().get(0).getCost(), 0.001);
        assertEquals("shoot", snap.getPlan().get(1).getName());
        assertEquals("collect", snap.getCurrentAction());
        assertTrue(snap.getPlan().get(0).isCurrent());
        assertFalse(snap.getPlan().get(1).isCurrent());
        assertEquals("FOUND", snap.getPlanStatus());
        assertEquals(4.0, snap.getPlanTotalCost(), 0.001);
        assertTrue(snap.getMissingFacts().isEmpty());
        // World as sensed on the last tick, without sensing again.
        assertEquals(2, snap.getWorldFacts().size());
    }

    @Test
    void unreachableGoalExplainsMissingFacts() {
        GoapAgentImpl agent = new GoapAgentImpl(
                () -> WorldState.empty(),
                WorldState.empty().with(SCORED, 1),
                Collections.singletonList(
                        GoapAction.named("collect").effect(HAS, true).build()));
        agent.tick();

        GoapSnapshot snap = agent.snapshot();
        assertTrue(snap.getPlan().isEmpty());
        assertEquals("UNREACHABLE", snap.getPlanStatus());
        assertTrue(snap.getPlanExplanation() != null
                && !snap.getPlanExplanation().isEmpty());
        assertEquals(1, snap.getMissingFacts().size());
        assertEquals("scored", snap.getMissingFacts().get(0).getFact());
    }

    @Test
    void snapshotDoesNotTickOrSense() {
        int[] senses = {0};
        GoapAgentImpl agent = new GoapAgentImpl(
                () -> {
                    senses[0]++;
                    return WorldState.empty();
                },
                WorldState.empty().with(SCORED, 1),
                Collections.emptyList());
        agent.snapshot();
        agent.snapshot();
        assertEquals(0, senses[0]);
        assertEquals(0, agent.replans());
    }
}
