package com.rmsftc.actors;

import com.rmsftc.actors.core.Actor;
import com.rmsftc.actors.core.ActorSystemImpl;
import com.rmsftc.actors.logging.Fault;
import com.rmsftc.actors.logging.Faults;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Named faults: dead letters raise, system reset clears. */
class FaultsTest {

    static class Worker extends Actor<String> {
        Worker(String name) {
            super(name);
        }

        @Override
        protected void receive(String message) {
            if (message.equals("boom")) {
                throw new RuntimeException("boom");
            }
        }
    }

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
    void deadLettersRaiseAndResetClears() {
        capture();
        ActorSystemImpl system = new ActorSystemImpl();
        Worker worker = new Worker("worker");
        system.spawn(worker);
        system.tick();
        system.stop(worker);
        worker.ref().tell("late");
        system.tick();
        assertEquals(1, system.deadLetters().size());
        assertEquals(1, raised.size());
        assertTrue(raised.get(0).startsWith("DEAD_LETTER: dead letter"),
                raised.toString());

        system.reset();
        assertEquals(1, cleared.size());
        assertEquals(Fault.DEAD_LETTER, cleared.get(0));
    }

    @Test
    void handlerFailureRaisesDeadLetterFault() {
        capture();
        ActorSystemImpl system = new ActorSystemImpl();
        Worker worker = new Worker("fragile");
        system.spawn(worker);
        system.tick();
        worker.ref().tell("boom");
        system.tick();
        assertEquals(1, raised.size());
        assertTrue(raised.get(0).contains("handler threw"),
                raised.toString());
        system.reset();
    }

    @Test
    void throwingSinkNeverBreaksActors() {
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
        ActorSystemImpl system = new ActorSystemImpl();
        Worker worker = new Worker("worker");
        system.spawn(worker);
        system.tick();
        system.stop(worker);
        worker.ref().tell("late");
        system.tick();
        assertEquals(1, system.deadLetters().size());
        system.reset();
    }
}
