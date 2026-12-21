package com.rmsftc.goap;

import com.rmsftc.utils.logger.Logger;
import com.rmsftc.goap.agent.GoapAgentImpl;
import com.rmsftc.goap.agent.GoapGoal;
import com.rmsftc.goap.core.Fact;
import com.rmsftc.goap.core.GoapAction;
import com.rmsftc.goap.core.WorldState;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GoapAgentImplTest {
    static final Fact<Boolean> HAS = Fact.of(false);
    static final Fact<Boolean> AT_SPEED = Fact.of(false);
    static final Fact<Boolean> KEY = Fact.of(false);
    static final Fact<Integer> SCORED = Fact.of(0);

    @AfterEach
    void tearDown() {
        Logger.reset();
    }

    @Test
    void executesWholePlanWithoutReplanning() {
        boolean[] has = {false};
        boolean[] speed = {false};
        int[] scored = {0};
        List<String> performed = new ArrayList<>();
        List<GoapAction> actions = Arrays.asList(
                GoapAction.named("collect").requires(HAS, false).effect(HAS, true)
                        .cost(3).perform(() -> {
                            has[0] = true;
                            performed.add("collect");
                        }).doneWhen(() -> has[0]).build(),
                GoapAction.named("spinUp").requires(AT_SPEED, false)
                        .effect(AT_SPEED, true).cost(1).perform(() -> {
                            speed[0] = true;
                            performed.add("spinUp");
                        }).doneWhen(() -> speed[0]).build(),
                GoapAction.named("shoot").requires(HAS, true).requires(AT_SPEED, true)
                        .effect(SCORED, 1).cost(1).perform(() -> {
                            scored[0] = 1;
                            performed.add("shoot");
                        }).doneWhen(() -> scored[0] == 1).build());
        GoapAgentImpl agent = new GoapAgentImpl(
                () -> WorldState.empty().with(HAS, has[0])
                        .with(AT_SPEED, speed[0]).with(SCORED, scored[0]),
                WorldState.empty().with(SCORED, 1), actions);

        agent.tick();
        assertEquals(2, agent.currentPlan().size());
        agent.tick();
        assertEquals(1, agent.currentPlan().size());
        agent.tick();
        assertEquals(0, agent.currentPlan().size());
        assertEquals("shoot", agent.currentAction().getName());
        agent.tick();
        assertTrue(agent.goalReached());
        assertNull(agent.currentAction());
        assertNull(agent.activeGoal());
        assertEquals(3, performed.size());
        assertEquals("shoot", performed.get(2));
        assertEquals(1, agent.replans()); // plan kept, not replanned per action
    }

    @Test
    void multiTickActionPerformedOnce() {
        boolean[] done = {false};
        int[] performs = {0};
        List<Boolean> ends = new ArrayList<>();
        GoapAction slow = GoapAction.named("slow").effect(SCORED, 1)
                .perform(() -> performs[0]++)
                .doneWhen(() -> done[0])
                .onEnd(ends::add)
                .build();
        GoapAgentImpl agent = new GoapAgentImpl(
                () -> WorldState.empty().with(SCORED, done[0] ? 1 : 0),
                WorldState.empty().with(SCORED, 1),
                Collections.singletonList(slow));
        agent.tick();
        agent.tick();
        agent.tick();
        assertEquals(1, performs[0]);
        assertEquals("slow", agent.currentAction().getName());
        assertEquals(1, agent.replans());
        done[0] = true;
        agent.tick();
        assertTrue(agent.goalReached());
        assertEquals(Arrays.asList(true), ends);
    }

    @Test
    void preconditionLostMidActionAbortsAndReplans() {
        boolean[] key = {true};
        int[] scored = {0};
        List<Boolean> ends = new ArrayList<>();
        List<GoapAction> actions = Arrays.asList(
                GoapAction.named("keyed").requires(KEY, true).effect(SCORED, 1)
                        .cost(1).perform(() -> {
                        }).doneWhen(() -> false)
                        .onEnd(ends::add).build(),
                GoapAction.named("fallback").requires(KEY, false).effect(SCORED, 1)
                        .cost(5).perform(() -> scored[0] = 1)
                        .doneWhen(() -> scored[0] == 1).build());
        GoapAgentImpl agent = new GoapAgentImpl(
                () -> WorldState.empty().with(KEY, key[0]).with(SCORED, scored[0]),
                WorldState.empty().with(SCORED, 1), actions);
        agent.tick();
        assertEquals("keyed", agent.currentAction().getName());
        key[0] = false; // world diverged
        agent.tick();
        assertNull(agent.currentAction());
        assertEquals(Arrays.asList(false), ends); // aborted
        agent.tick(); // replan picks fallback
        assertEquals("fallback", agent.currentAction().getName());
        assertEquals(2, agent.replans());
        agent.tick();
        assertTrue(agent.goalReached());
    }

    @Test
    void nextPlannedActionInvalidReplansSameTick() {
        boolean[] has = {false};
        boolean[] key = {true};
        int[] scored = {0};
        List<GoapAction> actions = Arrays.asList(
                GoapAction.named("collect").effect(HAS, true).cost(1)
                        .perform(() -> has[0] = true).doneWhen(() -> has[0]).build(),
                GoapAction.named("keyedShoot").requires(HAS, true).requires(KEY, true)
                        .effect(SCORED, 1).cost(1)
                        .perform(() -> scored[0] = 1)
                        .doneWhen(() -> scored[0] == 1).build(),
                GoapAction.named("plainShoot").requires(HAS, true)
                        .effect(SCORED, 1).cost(5)
                        .perform(() -> scored[0] = 1)
                        .doneWhen(() -> scored[0] == 1).build());
        GoapAgentImpl agent = new GoapAgentImpl(
                () -> WorldState.empty().with(HAS, has[0])
                        .with(KEY, key[0]).with(SCORED, scored[0]),
                WorldState.empty().with(SCORED, 1), actions);
        agent.tick(); // plan collect -> keyedShoot, collect runs
        assertEquals("collect", agent.currentAction().getName());
        key[0] = false; // keyedShoot no longer fits
        agent.tick(); // collect done, discard rest, replan, plainShoot runs
        assertEquals("plainShoot", agent.currentAction().getName());
        assertEquals(2, agent.replans());
        agent.tick();
        assertTrue(agent.goalReached());
    }

    @Test
    void higherPriorityGoalPreempts() {
        boolean[] urgent = {false};
        boolean[] lowDone = {false};
        boolean[] highDone = {false};
        List<Boolean> lowEnds = new ArrayList<>();
        List<GoapAction> actions = Arrays.asList(
                GoapAction.named("lowWork").effect(HAS, true).cost(1)
                        .perform(() -> {
                        }).doneWhen(() -> lowDone[0])
                        .onEnd(lowEnds::add).build(),
                GoapAction.named("highWork").effect(AT_SPEED, true).cost(1)
                        .perform(() -> highDone[0] = true)
                        .doneWhen(() -> highDone[0]).build());
        List<GoapGoal> goals = Arrays.asList(
                GoapGoal.named("low", WorldState.empty().with(HAS, true))
                        .priority(1).build(),
                GoapGoal.named("high", WorldState.empty().with(AT_SPEED, true))
                        .priority(5).activeWhen(() -> urgent[0]).build());
        GoapAgentImpl agent = new GoapAgentImpl(
                () -> WorldState.empty().with(HAS, lowDone[0])
                        .with(AT_SPEED, highDone[0]),
                goals, actions);
        agent.tick();
        assertEquals("low", agent.activeGoal().getName());
        assertEquals("lowWork", agent.currentAction().getName());
        urgent[0] = true;
        agent.tick();
        assertEquals("high", agent.activeGoal().getName());
        assertEquals("highWork", agent.currentAction().getName());
        assertEquals(Arrays.asList(false), lowEnds); // preempted = aborted
    }

    @Test
    void completedGoalEndsNaturallyBeforeSelectingTheNextGoal() {
        boolean[] has = {false};
        List<Boolean> ends = new ArrayList<>();
        GoapAction collect = GoapAction.named("collect").effectTrue(HAS)
                .perform(() -> has[0] = true)
                .onEnd(ends::add).build();
        GoapAction spin = GoapAction.named("spin").effectTrue(AT_SPEED)
                .doneWhen(() -> false).build();
        GoapAgentImpl agent = new GoapAgentImpl(
                () -> WorldState.empty().with(HAS, has[0]),
                Arrays.asList(
                        GoapGoal.named("collect").setTrue(HAS).priority(2).build(),
                        GoapGoal.named("spin").setTrue(AT_SPEED).build()),
                Arrays.asList(collect, spin));

        agent.tick();
        agent.tick();

        assertEquals(Collections.singletonList(true), ends);
        assertEquals("spin", agent.currentAction().getName());
    }

    @Test
    void deactivatingTheOnlyUnsatisfiedGoalAbortsItsAction() {
        boolean[] active = {true};
        List<Boolean> ends = new ArrayList<>();
        GoapAction collect = GoapAction.named("collect").effectTrue(HAS)
                .doneWhen(() -> false).onEnd(ends::add).build();
        GoapGoal goal = GoapGoal.named("collect").setTrue(HAS)
                .activeWhen(() -> active[0]).build();
        GoapAgentImpl agent = new GoapAgentImpl(WorldState::empty,
                Collections.singletonList(goal), Collections.singletonList(collect));
        agent.tick();

        active[0] = false;
        agent.tick();

        assertEquals(Collections.singletonList(false), ends);
        assertNull(agent.currentAction());
        assertNull(agent.activeGoal());
    }

    @Test
    void noPlanBacksOffAndLogsOnce() {
        List<String> logs = new ArrayList<>();
        Logger.attachSink((caption, message) -> logs.add(message));
        GoapAction shoot = GoapAction.named("shoot").requires(HAS, true)
                .effect(SCORED, 1).build(); // HAS can never become true
        GoapAgentImpl agent = new GoapAgentImpl(
                () -> WorldState.empty(),
                WorldState.empty().with(SCORED, 1),
                Collections.singletonList(shoot));
        agent.tick();
        assertEquals(1, agent.replans());
        assertTrue(agent.ticksUntilReplan() > 0);
        assertNull(agent.currentAction());
        for (int i = 0; i < 99; i++) {
            agent.tick();
        }
        // attempts at ticks 1, 7, 18, 39, 80 — not every tick
        assertEquals(5, agent.replans());
        long noPlanLogs = logs.stream()
                .filter(m -> m.contains("no plan")).count();
        assertEquals(1, noPlanLogs);
        assertFalse(agent.goalReached());
    }

    @Test
    void noPlanBackoffRecoversWhenWorldChanges() {
        boolean[] key = {false};
        int[] scored = {0};
        GoapAction keyed = GoapAction.named("keyed").requires(KEY, true)
                .effect(SCORED, 1).perform(() -> scored[0] = 1)
                .doneWhen(() -> scored[0] == 1).build();
        GoapAgentImpl agent = new GoapAgentImpl(
                () -> WorldState.empty().with(KEY, key[0]).with(SCORED, scored[0]),
                WorldState.empty().with(SCORED, 1),
                Collections.singletonList(keyed));
        for (int i = 0; i < 20; i++) {
            agent.tick();
        }
        assertNull(agent.currentAction());
        key[0] = true;
        for (int i = 0; i < 80 && !agent.goalReached(); i++) {
            agent.tick();
        }
        assertTrue(agent.goalReached());
    }

    @Test
    void maxCostNoPlanAlsoBacksOff() {
        GoapAction expensive = GoapAction.named("expensive").effect(SCORED, 1)
                .cost(50).build();
        GoapGoal goal = GoapGoal.named("score", WorldState.empty().with(SCORED, 1))
                .maxCost(30).build();
        GoapAgentImpl agent = new GoapAgentImpl(() -> WorldState.empty(),
                Collections.singletonList(goal),
                Collections.singletonList(expensive));
        for (int i = 0; i < 50; i++) {
            agent.tick();
        }
        assertNull(agent.currentAction());
        assertTrue(agent.replans() < 10);
        assertFalse(agent.goalReached());

        // same action under a cap it fits: plans and runs
        int[] scored = {0};
        GoapAction fits = GoapAction.named("fits").effect(SCORED, 1).cost(50)
                .perform(() -> scored[0] = 1).doneWhen(() -> scored[0] == 1).build();
        GoapGoal roomy = GoapGoal.named("score", WorldState.empty().with(SCORED, 1))
                .maxCost(50).build();
        GoapAgentImpl agent2 = new GoapAgentImpl(
                () -> WorldState.empty().with(SCORED, scored[0]),
                Collections.singletonList(roomy),
                Collections.singletonList(fits));
        agent2.tick();
        assertEquals("fits", agent2.currentAction().getName());
        agent2.tick();
        assertTrue(agent2.goalReached());
        assertEquals(1, agent2.replans());
    }

    @Test
    void goalAlreadyReachedDoesNothing() {
        GoapAgentImpl agent = new GoapAgentImpl(
                () -> WorldState.empty().with(SCORED, 1),
                WorldState.empty().with(SCORED, 1),
                Collections.emptyList());
        agent.tick();
        assertTrue(agent.goalReached());
        assertNull(agent.currentAction());
        assertEquals(0, agent.replans());
    }
}
