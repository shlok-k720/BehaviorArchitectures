package com.rmsftc.goap;

import com.rmsftc.goap.agent.GoapAgentImpl;
import com.rmsftc.goap.core.Fact;
import com.rmsftc.goap.core.GoapAction;
import com.rmsftc.goap.core.WorldState;
import com.rmsftc.goap.logging.Fault;
import com.rmsftc.goap.logging.Faults;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Named faults: no-plan raises, a successful plan clears. */
class FaultsTest {

    private static final Fact<Boolean> HAS = Fact.of(false);
    private static final Fact<Integer> SCORED = Fact.of(0);

    private final List<String> raised = new ArrayList<>();
    private final List<Fault> cleared = new ArrayList<>();

    private void capture() {
        Faults.setSink(new Faults.Sink() {
            @Override
            public void raise(Fault fault, String detail) {
                raised.add(fault + ": " + detail);
            }

            @Override
            public void clear(Fault fault) {
                cleared.add(fault);
            }
        });
    }

    @AfterEach
    void restore() {
        Faults.setSink(null);
    }

    @Test
    void noPlanRaisesAndSuccessfulPlanClears() {
        capture();
        boolean[] has = {false};
        GoapAction shoot = GoapAction.named("shoot").requires(HAS, true)
                .effect(SCORED, 1).perform(() -> { })
                .doneWhen(() -> true).build();
        GoapAgentImpl agent = new GoapAgentImpl(
                () -> WorldState.empty().with(HAS, has[0]),
                WorldState.empty().with(SCORED, 1),
                Collections.singletonList(shoot));

        agent.tick();
        assertEquals(1, raised.size());
        assertTrue(raised.get(0).startsWith("NO_PLAN: no plan for goal"),
                raised.toString());
        int clearsBefore = cleared.size();

        // World changes; wait out the backoff, then planning succeeds.
        has[0] = true;
        for (int i = 0; i < 40 && cleared.size() == clearsBefore; i++) {
            agent.tick();
        }
        assertEquals(clearsBefore + 1, cleared.size());
        assertEquals(Fault.NO_PLAN, cleared.get(cleared.size() - 1));
    }

    @Test
    void throwingSinkNeverBreaksPlanning() {
        Faults.setSink(new Faults.Sink() {
            @Override
            public void raise(Fault fault, String detail) {
                throw new RuntimeException("sink boom");
            }

            @Override
            public void clear(Fault fault) {
                throw new RuntimeException("sink boom");
            }
        });
        GoapAction shoot = GoapAction.named("shoot").requires(HAS, true)
                .effect(SCORED, 1).build();
        GoapAgentImpl agent = new GoapAgentImpl(
                () -> WorldState.empty(),
                WorldState.empty().with(SCORED, 1),
                Collections.singletonList(shoot));
        agent.tick();
        assertTrue(agent.ticksUntilReplan() > 0);
    }
}
