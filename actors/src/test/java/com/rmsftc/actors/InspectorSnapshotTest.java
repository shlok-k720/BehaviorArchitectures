package com.rmsftc.actors;

import com.rmsftc.actors.core.Actor;
import com.rmsftc.actors.core.ActorRef;
import com.rmsftc.actors.core.ActorSystemImpl;
import com.rmsftc.actors.inspect.ActorSnapshot;
import com.rmsftc.actors.inspect.ActorSystemSnapshot;
import com.rmsftc.actors.supervision.SupervisionStrategy;
import com.rmsftc.actors.supervision.Supervisor;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class InspectorSnapshotTest {

    static class Worker extends Actor<String> {
        final List<String> seen = new ArrayList<>();
        SupervisionStrategy strategy = SupervisionStrategy.RESTART;

        Worker(String name) {
            super(name);
        }

        @Override
        protected SupervisionStrategy supervisionStrategy() {
            return strategy;
        }

        @Override
        protected void receive(String message) {
            if (message.equals("boom")) {
                throw new RuntimeException("boom");
            }
            if (message.equals("later")) {
                stash(message);
                return;
            }
            seen.add(message);
        }
    }

    @Test
    void mailboxCountsAndSupervisionAreShown() {
        ActorSystemImpl system = new ActorSystemImpl();
        system.setMessageBudget(4);
        Worker worker = new Worker("intake");
        ActorRef<String> ref = system.spawn(worker);
        ref.tell("a");
        ref.tell("b");

        ActorSystemSnapshot snap = system.snapshot();
        assertEquals(4, snap.getMessageBudget());
        assertEquals(1, snap.getActors().size());
        ActorSnapshot actor = snap.getActors().get(0);
        assertEquals("intake", actor.getName());
        assertEquals(2, actor.getPendingMessages());
        assertEquals(0, actor.getMessagesProcessed());
        assertEquals("FifoMailbox", actor.getMailboxType());
        assertEquals("RESTART", actor.getSupervisionStrategy());
        assertFalse(actor.isStopped());
        assertFalse(actor.isSupervisor());
        assertEquals(-1, actor.getRestarts());

        system.tick();
        ActorSnapshot after = system.snapshot().getActors().get(0);
        assertEquals(0, after.getPendingMessages());
        assertEquals(2, after.getMessagesProcessed());
        assertEquals(2, worker.seen.size());
    }

    @Test
    void failuresAndStashAreCounted() {
        ActorSystemImpl system = new ActorSystemImpl();
        Worker worker = new Worker("shooter");
        // RESUME, not RESTART: a restart clears the stash and counters.
        worker.strategy = SupervisionStrategy.RESUME;
        ActorRef<String> ref = system.spawn(worker);
        ref.tell("later");
        ref.tell("boom");
        system.tick();

        ActorSnapshot actor = system.snapshot().getActors().get(0);
        assertEquals(1, actor.getStashedMessages());
        assertEquals(1, actor.getFailures());
    }

    @Test
    void supervisorChildrenAndRestartsAreShown() {
        ActorSystemImpl system = new ActorSystemImpl();
        Supervisor<String> supervisor = Supervisor.create("robot");
        supervisor.supervise("intake", () -> new Worker("intake"));
        supervisor.supervise("shooter", () -> new Worker("shooter"));
        system.spawn(supervisor);
        system.tick();

        ActorSystemSnapshot snap = system.snapshot();
        ActorSnapshot sup = null;
        for (ActorSnapshot actor : snap.getActors()) {
            if (actor.isSupervisor()) sup = actor;
        }
        assertTrue(sup != null, "supervisor actor present in " + snap.getActors());
        assertEquals("robot", sup.getName());
        assertEquals(2, sup.getSupervisedChildren().size());
        assertTrue(sup.getSupervisedChildren().contains("intake"));
        assertTrue(sup.getSupervisedChildren().contains("shooter"));
        assertEquals(0, sup.getRestarts());
        assertTrue(sup.isAutoRestart());
    }

    @Test
    void deadLettersAreShown() {
        ActorSystemImpl system = new ActorSystemImpl();
        Worker worker = new Worker("gone");
        ActorRef<String> ref = system.spawn(worker);
        system.stop(worker);
        ref.tell("anyone there?");

        ActorSystemSnapshot snap = system.snapshot();
        assertEquals(1, snap.getDeadLetters().size());
        assertEquals("gone", snap.getDeadLetters().get(0).getRecipient());
        assertEquals("anyone there?", snap.getDeadLetters().get(0).getMessage());
        // stop() unregisters the actor, so it leaves the system snapshot;
        // its own snapshot still reports stopped.
        assertTrue(snap.getActors().isEmpty());
        assertTrue(worker.snapshot().isStopped());
    }

    @Test
    void snapshotDoesNotTick() {
        ActorSystemImpl system = new ActorSystemImpl();
        Worker worker = new Worker("idle");
        ActorRef<String> ref = system.spawn(worker);
        ref.tell("a");
        system.snapshot();
        system.snapshot();
        assertTrue(worker.seen.isEmpty());
        assertEquals(1, system.snapshot().getActors().get(0).getPendingMessages());
    }
}
