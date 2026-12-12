package com.rmsftc.goap;

import com.rmsftc.goap.agent.GoapAgent;
import com.rmsftc.goap.core.Fact;
import com.rmsftc.goap.core.GoapAction;
import com.rmsftc.goap.core.WorldState;
import com.rmsftc.goap.planner.AStarPlanner;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GoapTest {
    static final Fact<Boolean> HAS = Fact.of("hasPollen", false);
    static final Fact<Boolean> AT_SPEED = Fact.of("atSpeed", false);
    static final Fact<Integer> SCORED = Fact.of("scored", 0);

    @Test
    void plansAndExecutes() {
        boolean[] has = {false};
        boolean[] speed = {false};
        int[] scored = {0};
        List<GoapAction> actions = Arrays.asList(
                GoapAction.named("collect").requires(HAS, false).effect(HAS, true)
                        .cost(3).perform(() -> has[0] = true).build(),
                GoapAction.named("spinUp").requires(AT_SPEED, false).effect(AT_SPEED, true)
                        .cost(1).perform(() -> speed[0] = true).build(),
                GoapAction.named("shoot").requires(HAS, true).requires(AT_SPEED, true)
                        .effect(HAS, false).effect(SCORED, 1).cost(1)
                        .perform(() -> {
                            has[0] = false;
                            scored[0] = 1;
                        }).build());
        WorldState goal = WorldState.empty().with(SCORED, 1);
        List<GoapAction> plan = new AStarPlanner().plan(WorldState.empty(), goal, actions);
        assertEquals(3, plan.size());
        assertEquals("shoot", plan.get(2).getName());

        GoapAgent agent = new GoapAgent(
                () -> WorldState.empty().with(HAS, has[0])
                        .with(AT_SPEED, speed[0]).with(SCORED, scored[0]),
                goal, actions);
        for (int i = 0; i < 10 && !agent.goalReached(); i++) {
            agent.tick();
        }
        assertTrue(agent.goalReached());
    }
}
