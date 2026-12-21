package com.rmsftc.goap;

import com.rmsftc.goap.agent.GoapAgentImpl;
import com.rmsftc.goap.agent.GoapGoal;
import com.rmsftc.goap.core.Fact;
import com.rmsftc.goap.core.GoapAction;
import com.rmsftc.goap.core.WorldState;
import com.rmsftc.utils.logger.LogLevel;
import com.rmsftc.utils.logger.Logger;
import com.rmsftc.goap.logging.LogType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Typed logging: goal selection/reached, action start/finish/abort,
 * and plan discards are visible; quiet drops INFO but not WARN.
 */
class LoggingTest {
    static final Fact<Boolean> HAS = Fact.of(false);
    static final Fact<Boolean> KEY = Fact.of(false);
    static final Fact<Integer> SCORED = Fact.of(0);

    private final List<String> events = new ArrayList<>();
    private final List<LogLevel> levels = new ArrayList<>();

    @BeforeEach
    void capture() {
        Logger.reset();
        Logger.setEnabledTypes(LogType.GOAP);
        Logger.attachSink((type, level, caption, message) -> {
            assertEquals(LogType.GOAP, type);
            levels.add(level);
            events.add(message);
        });
    }

    @AfterEach
    void restore() {
        Logger.reset();
                    }

    private boolean anyMessage(String fragment) {
        return events.stream().anyMatch(line -> line.contains(fragment));
    }

    @Test
    void goalPlanActionAndReachedAreLogged() {
        boolean[] has = {false};
        int[] scored = {0};
        List<GoapAction> actions = Arrays.asList(
                GoapAction.named("collect").effect(HAS, true)
                        .perform(() -> has[0] = true)
                        .doneWhen(() -> has[0]).build(),
                GoapAction.named("shoot").requires(HAS, true)
                        .effect(SCORED, 1)
                        .perform(() -> scored[0] = 1)
                        .doneWhen(() -> scored[0] == 1).build());
        GoapAgentImpl agent = new GoapAgentImpl(
                () -> WorldState.empty().with(HAS, has[0])
                        .with(SCORED, scored[0]),
                Collections.singletonList(GoapGoal.named(
                        "score", WorldState.empty().with(SCORED, 1)).build()),
                actions);

        agent.tick();
        agent.tick();
        agent.tick();

        assertTrue(anyMessage("goal score selected"));
        assertTrue(anyMessage("goal score plan"));
        assertTrue(anyMessage("action collect started"));
        assertTrue(anyMessage("action collect finished (done)"));
        assertTrue(anyMessage("action shoot started"));
        assertTrue(anyMessage("goal score reached"));
    }

    @Test
    void abortedActionAndDiscardedPlanSayWhy() {
        boolean[] key = {true};
        int[] scored = {0};
        List<GoapAction> actions = Arrays.asList(
                GoapAction.named("keyed").requires(KEY, true)
                        .effect(SCORED, 1).perform(() -> {
                        }).doneWhen(() -> false).build(),
                GoapAction.named("fallback").requires(KEY, false)
                        .effect(SCORED, 1)
                        .perform(() -> scored[0] = 1)
                        .doneWhen(() -> scored[0] == 1).build());
        GoapAgentImpl agent = new GoapAgentImpl(
                () -> WorldState.empty().with(KEY, key[0])
                        .with(SCORED, scored[0]),
                WorldState.empty().with(SCORED, 1), actions);

        agent.tick();
        key[0] = false;
        agent.tick();

        assertTrue(anyMessage(
                "action keyed aborted (preconditions lost, replanning)"));
    }

    @Test
    void quietFilterDropsInfoButNoPlanWarnStillPasses() {
        Logger.setEnabledTypes();
        GoapAction shoot = GoapAction.named("shoot").requires(HAS, true)
                .effect(SCORED, 1).build();
        GoapAgentImpl agent = new GoapAgentImpl(
                () -> WorldState.empty(),
                WorldState.empty().with(SCORED, 1),
                Collections.singletonList(shoot));
        agent.tick();

        assertTrue(events.stream().noneMatch(line ->
                line.contains("selected")));
        assertTrue(anyMessage("no plan for goal"));
        assertEquals(Collections.singletonList(LogLevel.WARN), levels);
    }

    @Test
    void aThrowingSenseLogsAnErrorAndPropagates() {
        GoapAgentImpl agent = new GoapAgentImpl(
                () -> {
                    throw new IllegalStateException("sensor boom");
                },
                WorldState.empty().with(SCORED, 1),
                Collections.emptyList());
        assertThrows(IllegalStateException.class, agent::tick);
        assertTrue(anyMessage("tick threw"));
        assertTrue(levels.contains(LogLevel.ERROR));
    }
}
