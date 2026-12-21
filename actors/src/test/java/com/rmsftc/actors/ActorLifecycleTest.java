package com.rmsftc.actors;

import com.rmsftc.utils.logger.Logger;
import com.rmsftc.actors.core.Actor;
import com.rmsftc.actors.core.ActorRef;
import com.rmsftc.actors.core.ActorSystemImpl;
import com.rmsftc.actors.core.Actors;
import com.rmsftc.actors.messaging.AskHandle;
import com.rmsftc.actors.messaging.TimerHandle;
import com.rmsftc.actors.supervision.SupervisionStrategy;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ActorLifecycleTest {
    static class Counter extends Actor<String> {
        final List<String> seen = new ArrayList<>();
        int starts;
        int stops;
        int ticks;
        SupervisionStrategy strategy = SupervisionStrategy.RESUME;
        boolean throwOnTick;
        boolean heldOnce;

        Counter(String name) {
            super(name);
        }

        @Override
        protected void onStart() {
            starts++;
        }

        @Override
        protected void onStop() {
            stops++;
        }

        @Override
        protected void onTick() {
            ticks++;
            if (throwOnTick) {
                throw new RuntimeException("tick boom");
            }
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
            if (message.equals("hold") && !heldOnce) {
                heldOnce = true;
                stash(message);
                return;
            }
            if (message.equals("release")) {
                unstashAll();
                return;
            }
            if (message.equals("arm")) {
                scheduleOnce(0, "ding");
                return;
            }
            seen.add(message);
        }
    }

    static final class Query {
        final ActorRef<Integer> replyTo;

        Query(ActorRef<Integer> replyTo) {
            this.replyTo = replyTo;
        }
    }

    @AfterEach
    void tearDown() {
        Actors.reset();
        Logger.reset();
    }

    @Test
    void lifecycleStartTickStop() {
        ActorSystemImpl system = new ActorSystemImpl();
        Counter counter = new Counter("c");
        ActorRef<String> ref = system.spawn(counter);
        assertEquals("c", ref.getName());
        assertEquals("c", counter.getName());
        ref.tell("a");
        ref.tell("b");
        assertEquals(2, counter.pendingMessages());
        system.tick();
        assertEquals(Arrays.asList("a", "b"), counter.seen);
        assertEquals(1, counter.starts);
        assertEquals(2, counter.messagesProcessed());
        assertEquals(0, counter.failures());
        assertFalse(counter.isStopped());
        system.tick(); // onTick runs even with no mail
        assertEquals(2, counter.ticks);
        system.stop(counter);
        assertTrue(counter.isStopped());
        assertEquals(1, counter.stops);
        assertTrue(system.registered().isEmpty());
        system.tick();
        assertEquals(2, counter.ticks); // no tick hook after stop
    }

    @Test
    void stoppedActorRespawns() {
        ActorSystemImpl system = new ActorSystemImpl();
        Counter counter = new Counter("c");
        system.spawn(counter);
        counter.ref().tell("a");
        system.tick();
        system.stop(counter);
        counter.ref().tell("lost");
        assertEquals(1, system.deadLetters().size());
        assertEquals("actor stopped", system.deadLetters().get(0).reason);

        system.spawn(counter); // respawn the same instance
        assertFalse(counter.isStopped());
        counter.ref().tell("b");
        system.tick();
        assertEquals(Arrays.asList("a", "b"), counter.seen);
        assertEquals(2, counter.starts);
    }

    @Test
    void respawnIntoAnotherSystem() {
        ActorSystemImpl first = new ActorSystemImpl();
        ActorSystemImpl second = new ActorSystemImpl();
        Counter counter = new Counter("c");
        first.spawn(counter);
        first.stop(counter);
        second.spawn(counter);
        counter.ref().tell("x");
        second.tick();
        assertEquals(Arrays.asList("x"), counter.seen);
        assertEquals(1, second.registered().size());
        assertTrue(first.registered().isEmpty());
    }

    @Test
    void messageBudgetLimitsPerTick() {
        ActorSystemImpl system = new ActorSystemImpl();
        Counter counter = new Counter("c");
        system.spawn(counter);
        system.setMessageBudget(2);
        for (int i = 0; i < 5; i++) {
            counter.ref().tell("m" + i);
        }
        system.tick();
        assertEquals(2, counter.seen.size());
        system.tick();
        assertEquals(4, counter.seen.size());
        system.setMessageBudget(0); // clamped to 1
        system.tick();
        assertEquals(5, counter.seen.size());
    }

    @Test
    void becomeStackedAndUnbecome() {
        ActorSystemImpl system = new ActorSystemImpl();
        Counter counter = new Counter("c");
        system.spawn(counter);
        counter.becomeStacked(m -> counter.seen.add("stacked:" + m));
        counter.ref().tell("1");
        system.tick();
        counter.unbecome();
        counter.ref().tell("2");
        system.tick();
        counter.become(m -> counter.seen.add("replaced:" + m));
        counter.ref().tell("3");
        system.tick();
        counter.unbecome(); // back to receive
        counter.unbecome(); // empty stack: no-op
        counter.ref().tell("4");
        system.tick();
        assertEquals(Arrays.asList("stacked:1", "2", "replaced:3", "4"), counter.seen);
    }

    @Test
    void stashAndUnstashAllOrder() {
        ActorSystemImpl system = new ActorSystemImpl();
        Counter counter = new Counter("c");
        system.spawn(counter);
        counter.ref().tell("hold");
        counter.ref().tell("release");
        counter.ref().tell("y");
        system.tick();
        // hold was stashed, release unstashes it ahead of y
        assertEquals(Arrays.asList("hold", "y"), counter.seen);
        assertEquals(0, counter.stashedMessages());
    }

    @Test
    void timersOncePeriodicAndCancel() throws Exception {
        ActorSystemImpl system = new ActorSystemImpl();
        Counter counter = new Counter("c");
        system.spawn(counter);
        counter.scheduleOnce(0, "now");
        TimerHandle cancelled = counter.scheduleOnce(30, "never");
        cancelled.cancel();
        assertTrue(cancelled.isCancelled());
        system.tick();
        assertEquals(Arrays.asList("now"), counter.seen);
        Thread.sleep(50);
        system.tick();
        assertEquals(Arrays.asList("now"), counter.seen);

        TimerHandle periodic = counter.schedulePeriodic(1, "ping");
        Thread.sleep(5);
        system.tick();
        Thread.sleep(5);
        system.tick();
        assertEquals(Arrays.asList("now", "ping", "ping"), counter.seen);
        periodic.cancel();
        Thread.sleep(5);
        system.tick();
        assertEquals(3, counter.seen.size());
    }

    @Test
    void timerScheduledInsideHandlerFiresNextTick() {
        ActorSystemImpl system = new ActorSystemImpl();
        Counter counter = new Counter("c");
        system.spawn(counter);
        counter.ref().tell("arm");
        system.tick();
        assertTrue(counter.seen.isEmpty());
        system.tick();
        assertEquals(Arrays.asList("ding"), counter.seen);
    }

    @Test
    void askRepliesAndAskStoppedGoesToDeadLetters() throws Exception {
        ActorSystemImpl system = new ActorSystemImpl();
        Actor<Query> answerer = new Actor<Query>("answerer") {
            @Override
            protected void receive(Query query) {
                query.replyTo.tell(42);
            }
        };
        ActorRef<Query> ref = system.spawn(answerer);
        AskHandle<Integer> ask = ref.ask(Query::new);
        assertFalse(ask.isDone());
        system.tick();
        system.tick();
        assertTrue(ask.isDone());
        assertEquals(42, ask.get());

        system.stop(answerer);
        AskHandle<Integer> lost = ref.ask(Query::new).withTimeout(1);
        system.tick();
        assertFalse(lost.isDone());
        assertEquals(1, system.deadLetters().size());
        Thread.sleep(5);
        assertTrue(lost.isTimedOut());
    }

    @Test
    void askUnspawnedActorThrowsInsteadOfUsingGlobalSystem() {
        Counter counter = new Counter("never-spawned");
        assertThrows(IllegalStateException.class,
                () -> counter.ref().ask(replyTo -> "hi"));
        assertTrue(Actors.registered().isEmpty());
    }

    @Test
    void resumeStrategyDropsFailingMessageAndContinues() {
        ActorSystemImpl system = new ActorSystemImpl();
        Counter counter = new Counter("c");
        system.spawn(counter);
        counter.ref().tell("a");
        counter.ref().tell("boom");
        counter.ref().tell("b");
        system.tick();
        assertEquals(Arrays.asList("a", "b"), counter.seen);
        assertEquals(1, counter.failures());
        assertEquals(1, system.deadLetters().size());
        assertTrue(system.deadLetters().get(0).reason.startsWith("handler threw"));
        assertFalse(counter.isStopped());
    }

    @Test
    void restartStrategyClearsMailboxAndRestarts() {
        ActorSystemImpl system = new ActorSystemImpl();
        Counter counter = new Counter("c");
        counter.strategy = SupervisionStrategy.RESTART;
        system.spawn(counter);
        counter.ref().tell("boom");
        counter.ref().tell("dropped");
        system.tick();
        assertTrue(counter.seen.isEmpty());
        assertEquals(1, counter.stops);
        assertEquals(2, counter.starts);
        assertFalse(counter.isStopped());
        counter.ref().tell("after");
        system.tick();
        assertEquals(Arrays.asList("after"), counter.seen);
    }

    @Test
    void stopStrategyStopsAndDeadLettersPendingAndLaterMail() {
        ActorSystemImpl system = new ActorSystemImpl();
        Counter counter = new Counter("c");
        counter.strategy = SupervisionStrategy.STOP;
        system.spawn(counter);
        counter.ref().tell("boom");
        counter.ref().tell("pending");
        system.tick();
        assertTrue(counter.isStopped());
        assertEquals(1, counter.stops);
        // handler failure + pending mail
        assertEquals(2, system.deadLetters().size());
        assertEquals("actor stopped with mail pending",
                system.deadLetters().get(1).reason);
        counter.ref().tell("later");
        assertEquals(3, system.deadLetters().size());
        assertEquals("actor stopped", system.deadLetters().get(2).reason);
        // and it can still be respawned afterwards
        system.spawn(counter);
        counter.ref().tell("back");
        system.tick();
        assertEquals(Arrays.asList("back"), counter.seen);
    }

    @Test
    void throwingOnTickIsCountedAndMailStillRuns() {
        ActorSystemImpl system = new ActorSystemImpl();
        Counter counter = new Counter("c");
        counter.throwOnTick = true;
        system.spawn(counter);
        counter.ref().tell("a");
        system.tick();
        assertEquals(Arrays.asList("a"), counter.seen);
        assertEquals(1, counter.failures());
        assertEquals(1, system.deadLetters().size());
    }

    @Test
    void spawnChildBeforeParentSpawnedDefersToParentSystem() {
        ActorSystemImpl system = new ActorSystemImpl();
        Counter parent = new Counter("parent");
        Counter child = new Counter("child");
        ActorRef<String> childRef = parent.spawnChild(child); // parent unspawned
        childRef.tell("queued");
        assertTrue(Actors.registered().isEmpty()); // not leaked to global
        system.spawn(parent);
        assertEquals(2, system.registered().size());
        assertEquals(Arrays.asList(child), parent.children());
        system.tick();
        assertEquals(Arrays.asList("queued"), child.seen);
        system.stop(parent);
        assertTrue(child.isStopped());
    }

    @Test
    void spawnChildAfterSpawnAndStopWithParent() {
        ActorSystemImpl system = new ActorSystemImpl();
        Counter parent = new Counter("parent");
        system.spawn(parent);
        Counter child = new Counter("child");
        parent.spawnChild(child);
        child.ref().tell("hi");
        system.tick();
        assertEquals(Arrays.asList("hi"), child.seen);
        system.stop(parent);
        assertTrue(child.isStopped());
        assertTrue(parent.children().isEmpty());
    }

    @Test
    void globalFacadeSpawnTickReset() {
        List<String> seen = new ArrayList<>();
        ActorRef<String> ref = Actors.spawn("facade",
                b -> b.on(String.class, (ctx, msg) -> seen.add(msg)));
        ref.tell("hello");
        Actors.tick();
        assertEquals(Arrays.asList("hello"), seen);
        assertEquals(1, Actors.registered().size());
        Actors.reset();
        assertTrue(Actors.registered().isEmpty());
        assertTrue(Actors.deadLetters().isEmpty());
    }

    @Test
    void deadLettersAreLogged() {
        List<String> logs = new ArrayList<>();
        Logger.attachSink((caption, message) -> logs.add(caption + ": " + message));
        Counter counter = new Counter("c");
        Actors.spawn(counter);
        Actors.stop(counter);
        counter.ref().tell("lost");
        // Spawn/start/stop also log; exactly one dead-letter line.
        assertEquals(1, logs.stream()
                .filter(line -> line.contains("dead letter to c")).count());
    }
}
