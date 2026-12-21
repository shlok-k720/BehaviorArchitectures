package com.rmsftc.actors;

import com.rmsftc.actors.core.Actor;
import com.rmsftc.actors.core.ActorSystemImpl;
import com.rmsftc.actors.core.Actors;
import com.rmsftc.actors.supervision.SupervisionStrategy;
import com.rmsftc.actors.supervision.Supervisor;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SupervisorTest {
    static class Child extends Actor<String> {
        final List<String> seen = new ArrayList<>();
        SupervisionStrategy strategy = SupervisionStrategy.RESUME;

        Child(String name) {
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
            seen.add(message);
        }
    }

    @AfterEach
    void tearDown() {
        Actors.reset();
    }

    private static Supervisor<String> supervisorWith(ActorSystemImpl system,
                                                     List<Child> created,
                                                     String childName) {
        Supervisor<String> supervisor = Supervisor.create("robot");
        supervisor.supervise(childName, () -> {
            Child child = new Child(childName);
            created.add(child);
            return child;
        });
        system.spawn(supervisor);
        return supervisor;
    }

    @Test
    void routesTellAndBroadcast() {
        ActorSystemImpl system = new ActorSystemImpl();
        List<Child> shooters = new ArrayList<>();
        List<Child> intakes = new ArrayList<>();
        Supervisor<String> supervisor = Supervisor.create("robot");
        supervisor.supervise("shooter", () -> {
            Child c = new Child("shooter");
            shooters.add(c);
            return c;
        });
        supervisor.supervise("intake", () -> {
            Child c = new Child("intake");
            intakes.add(c);
            return c;
        });
        system.spawn(supervisor);
        assertEquals(Arrays.asList("shooter", "intake"), supervisor.childNames());
        assertEquals("shooter", supervisor.child("shooter").getName());
        assertNull(supervisor.child("nope"));

        supervisor.tell("shooter", "spin");
        supervisor.broadcast("stop-all");
        system.tick();
        system.tick();
        assertEquals(Arrays.asList("spin", "stop-all"), shooters.get(0).seen);
        assertEquals(Arrays.asList("stop-all"), intakes.get(0).seen);
    }

    @Test
    void superviseBeforeSpawnStartsChildrenInSupervisorSystem() {
        ActorSystemImpl system = new ActorSystemImpl();
        List<Child> created = new ArrayList<>();
        Supervisor<String> supervisor = Supervisor.create("robot");
        supervisor.supervise("shooter", () -> {
            Child c = new Child("shooter");
            created.add(c);
            return c;
        });
        supervisor.tell("shooter", "queued");
        assertTrue(Actors.registered().isEmpty());
        system.spawn(supervisor);
        assertEquals(2, system.registered().size());
        system.tick();
        system.tick();
        assertEquals(Arrays.asList("queued"), created.get(0).seen);
    }

    @Test
    void unknownChildTellGoesToDeadLetters() {
        ActorSystemImpl system = new ActorSystemImpl();
        Supervisor<String> supervisor = supervisorWith(system, new ArrayList<>(), "shooter");
        supervisor.tell("nope", "hi");
        system.tick();
        assertEquals(1, system.deadLetters().size());
        assertEquals("nope", system.deadLetters().get(0).recipient);
        assertEquals("hi", system.deadLetters().get(0).message);
        assertTrue(system.deadLetters().get(0).reason.contains("unknown child"));
    }

    @Test
    void unknownChildRestartGoesToDeadLetters() {
        ActorSystemImpl system = new ActorSystemImpl();
        Supervisor<String> supervisor = supervisorWith(system, new ArrayList<>(), "shooter");
        supervisor.restart("nope");
        system.tick();
        assertEquals(1, system.deadLetters().size());
        assertEquals("nope", system.deadLetters().get(0).recipient);
        assertTrue(system.deadLetters().get(0).reason.contains("unknown child"));
        assertEquals(0, supervisor.restarts());
    }

    @Test
    void autoRestartOnTickWithoutSupervisorMessages() {
        ActorSystemImpl system = new ActorSystemImpl();
        List<Child> created = new ArrayList<>();
        Supervisor<String> supervisor = Supervisor.create("robot");
        supervisor.supervise("shooter", () -> {
            Child c = new Child("shooter");
            c.strategy = SupervisionStrategy.STOP;
            created.add(c);
            return c;
        });
        system.spawn(supervisor);
        created.get(0).ref().tell("boom");
        system.tick(); // child stops; tick hook may recreate it this same tick
        assertTrue(created.get(0).isStopped());
        system.tick(); // by now the tick hook has recreated it, no message sent
        assertEquals(1, supervisor.restarts());
        assertEquals(2, created.size());
        assertNotSame(created.get(0), created.get(1));
        supervisor.tell("shooter", "spin");
        system.tick();
        system.tick();
        assertEquals(Arrays.asList("spin"), created.get(1).seen);
        // old child deregistered, registry is supervisor + new child
        assertEquals(2, system.registered().size());
    }

    @Test
    void autoRestartOffLeavesChildStoppedUntilManualRestart() {
        ActorSystemImpl system = new ActorSystemImpl();
        List<Child> created = new ArrayList<>();
        Supervisor<String> supervisor = Supervisor.create("robot");
        supervisor.setAutoRestart(false);
        supervisor.supervise("shooter", () -> {
            Child c = new Child("shooter");
            c.strategy = SupervisionStrategy.STOP;
            created.add(c);
            return c;
        });
        system.spawn(supervisor);
        created.get(0).ref().tell("boom");
        system.tick();
        system.tick();
        system.tick();
        assertEquals(0, supervisor.restarts());
        assertEquals(1, created.size());
        supervisor.restart("shooter");
        system.tick();
        assertEquals(1, supervisor.restarts());
        assertEquals(2, created.size());
    }

    @Test
    void manualRestartRecreatesFreshChild() {
        ActorSystemImpl system = new ActorSystemImpl();
        List<Child> created = new ArrayList<>();
        Supervisor<String> supervisor = supervisorWith(system, created, "shooter");
        supervisor.tell("shooter", "spin");
        system.tick();
        system.tick();
        assertEquals(Arrays.asList("spin"), created.get(0).seen);
        supervisor.restart("shooter");
        system.tick();
        assertEquals(1, supervisor.restarts());
        assertTrue(created.get(0).isStopped());
        assertEquals(2, created.size());
        assertTrue(created.get(1).seen.isEmpty());
        assertEquals(2, system.registered().size());
    }

    @Test
    void restartUsesOwnSystemNotGlobal() {
        ActorSystemImpl system = new ActorSystemImpl();
        List<Child> created = new ArrayList<>();
        Supervisor<String> supervisor = supervisorWith(system, created, "shooter");
        supervisor.restart("shooter");
        system.tick();
        assertTrue(created.get(0).isStopped());
        assertEquals(2, system.registered().size());
        assertTrue(Actors.registered().isEmpty());
        assertTrue(Actors.deadLetters().isEmpty());
    }

    @Test
    void duplicateSuperviseStopsAndReplacesOldChild() {
        ActorSystemImpl system = new ActorSystemImpl();
        List<Child> first = new ArrayList<>();
        List<Child> second = new ArrayList<>();
        Supervisor<String> supervisor = supervisorWith(system, first, "shooter");
        supervisor.supervise("shooter", () -> {
            Child c = new Child("shooter");
            second.add(c);
            return c;
        });
        assertTrue(first.get(0).isStopped());
        assertEquals(2, system.registered().size()); // supervisor + replacement
        supervisor.tell("shooter", "spin");
        system.tick();
        system.tick();
        assertTrue(first.get(0).seen.isEmpty());
        assertEquals(Arrays.asList("spin"), second.get(0).seen);
    }

    @Test
    void duplicateSuperviseBeforeSpawnStopsPendingChild() {
        ActorSystemImpl system = new ActorSystemImpl();
        List<Child> first = new ArrayList<>();
        List<Child> second = new ArrayList<>();
        Supervisor<String> supervisor = Supervisor.create("robot");
        supervisor.supervise("shooter", () -> {
            Child c = new Child("shooter");
            first.add(c);
            return c;
        });
        supervisor.supervise("shooter", () -> {
            Child c = new Child("shooter");
            second.add(c);
            return c;
        });
        assertTrue(first.get(0).isStopped());
        system.spawn(supervisor);
        assertEquals(2, system.registered().size());
        assertTrue(system.registered().contains(second.get(0)));
    }

    @Test
    void superviseBehaviorTableOverload() {
        ActorSystemImpl system = new ActorSystemImpl();
        List<String> seen = new ArrayList<>();
        Supervisor<String> supervisor = Supervisor.create("robot");
        supervisor.supervise("shooter",
                b -> b.on(String.class, (ctx, msg) -> seen.add(msg)));
        system.spawn(supervisor);
        supervisor.tell("shooter", "spin");
        system.tick();
        system.tick();
        assertEquals(Arrays.asList("spin"), seen);
    }

    @Test
    void stoppingSupervisorStopsChildrenAndDoesNotResurrect() {
        ActorSystemImpl system = new ActorSystemImpl();
        List<Child> created = new ArrayList<>();
        Supervisor<String> supervisor = supervisorWith(system, created, "shooter");
        system.stop(supervisor);
        assertTrue(created.get(0).isStopped());
        system.tick();
        system.tick();
        assertEquals(0, supervisor.restarts());
        assertEquals(1, created.size());
    }
}
