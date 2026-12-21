package com.rmsftc.actors;

import com.rmsftc.utils.logger.Logger;
import com.rmsftc.actors.logging.LogType;
import com.rmsftc.actors.behavior.Behavior;
import com.rmsftc.actors.behavior.FunctionalActor;
import com.rmsftc.actors.core.Actor;
import com.rmsftc.actors.core.ActorRef;
import com.rmsftc.actors.core.ActorSystemImpl;
import com.rmsftc.actors.core.Actors;
import com.rmsftc.actors.core.PriorityActor;
import com.rmsftc.actors.mailbox.FifoMailbox;
import com.rmsftc.actors.mailbox.PriorityMailbox;
import com.rmsftc.actors.messaging.AskHandle;
import com.rmsftc.actors.messaging.DeadLetter;
import com.rmsftc.actors.messaging.TimerHandle;
import com.rmsftc.actors.metrics.ActorMetrics;
import com.rmsftc.actors.routing.Router;
import com.rmsftc.actors.supervision.SupervisionStrategy;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BehaviorRouterMailboxTest {
    static class Msg {
    }

    static final class Sub extends Msg {
    }

    static class Recorder extends Actor<String> {
        final List<String> seen = new ArrayList<>();

        Recorder(String name) {
            super(name);
        }

        @Override
        protected void receive(String message) {
            seen.add(message);
        }
    }

    @AfterEach
    void tearDown() {
        Actors.reset();
        Logger.reset();
    }

    @Test
    void behaviorTableDispatchesSubclassAndFallback() {
        ActorSystemImpl system = new ActorSystemImpl();
        List<String> seen = new ArrayList<>();
        FunctionalActor<Msg> actor = FunctionalActor.of("table", b -> b
                .on(Sub.class, (ctx, msg) -> seen.add("sub"))
                .otherwise((ctx, msg) -> seen.add("other")));
        ActorRef<Msg> ref = system.spawn(actor);
        ref.tell(new Sub());
        ref.tell(new Msg());
        system.tick();
        assertEquals(Arrays.asList("sub", "other"), seen);
    }

    @Test
    void behaviorFirstMatchingHandlerWins() {
        ActorSystemImpl system = new ActorSystemImpl();
        List<String> seen = new ArrayList<>();
        ActorRef<Msg> ref = system.spawn(FunctionalActor.of("table", b -> b
                .on(Msg.class, (ctx, msg) -> seen.add("base"))
                .on(Sub.class, (ctx, msg) -> seen.add("sub"))));
        ref.tell(new Sub());
        system.tick();
        assertEquals(Arrays.asList("base"), seen);
    }

    @Test
    void behaviorNoHandlerIsAFailureNotACrash() {
        ActorSystemImpl system = new ActorSystemImpl();
        List<String> seen = new ArrayList<>();
        ActorRef<Msg> ref = system.spawn(FunctionalActor.of("table", b -> b
                .on(Sub.class, (ctx, msg) -> seen.add("sub"))));
        ref.tell(new Msg());
        ref.tell(new Sub());
        system.tick();
        assertEquals(Arrays.asList("sub"), seen);
        assertEquals(1, system.deadLetters().size());
        assertTrue(system.deadLetters().get(0).reason.contains("No handler"));
    }

    @Test
    void behaviorContextPowers() {
        ActorSystemImpl system = new ActorSystemImpl();
        List<String> seen = new ArrayList<>();
        List<String> kidSeen = new ArrayList<>();
        ActorRef<String>[] kid = new ActorRef[1];
        ActorRef<String> ref = system.spawn(FunctionalActor.of("parent", b -> b
                .on(String.class, (ctx, msg) -> {
                    seen.add(msg);
                    if (msg.equals("spawn-kid")) {
                        kid[0] = ctx.spawnChild("kid",
                                kb -> kb.on(String.class, (c, m) -> kidSeen.add(m)));
                    } else if (msg.equals("self")) {
                        ctx.self().tell("from-self");
                    } else if (msg.equals("later")) {
                        ctx.scheduleOnce(0, "timer");
                    } else if (msg.equals("switch")) {
                        ctx.become(Behavior.<String>create()
                                .on(String.class, (c, m) -> seen.add("switched:" + m)));
                    }
                })));
        ref.tell("spawn-kid");
        ref.tell("self");
        ref.tell("later");
        system.tick();
        system.tick();
        kid[0].tell("hi-kid");
        ref.tell("switch");
        system.tick();
        ref.tell("after");
        system.tick();
        assertEquals(Arrays.asList("spawn-kid", "self", "later", "from-self",
                "timer", "switch", "switched:after"), seen);
        assertEquals(Arrays.asList("hi-kid"), kidSeen);
    }

    @Test
    void behaviorContextStashUnstashAndStacked() {
        ActorSystemImpl system = new ActorSystemImpl();
        List<String> seen = new ArrayList<>();
        boolean[] heldOnce = {false};
        ActorRef<String> ref = system.spawn(FunctionalActor.of("s", b -> b
                .on(String.class, (ctx, msg) -> {
                    if (msg.equals("hold") && !heldOnce[0]) {
                        heldOnce[0] = true;
                        ctx.stash(msg);
                    } else if (msg.equals("release")) {
                        ctx.unstashAll();
                    } else if (msg.equals("stack")) {
                        ctx.becomeStacked(Behavior.<String>create().on(String.class,
                                (c, m) -> {
                                    seen.add("stacked:" + m);
                                    c.unbecome();
                                }));
                    } else {
                        seen.add(msg);
                    }
                })));
        ref.tell("hold");
        ref.tell("x");
        ref.tell("release");
        system.tick();
        assertEquals(Arrays.asList("x", "hold"), seen);
        ref.tell("stack");
        ref.tell("one");
        ref.tell("two");
        system.tick();
        assertEquals(Arrays.asList("x", "hold", "stacked:one", "two"), seen);
    }

    @Test
    void routerRoundRobinBroadcastAndEmpty() {
        ActorSystemImpl system = new ActorSystemImpl();
        Recorder a = new Recorder("a");
        Recorder b = new Recorder("b");
        Router<String> router = new Router<>();
        router.tell("nobody"); // empty pool: no-op, no crash
        assertEquals(0, router.size());
        router.add(system.spawn(a)).add(system.spawn(b));
        assertEquals(2, router.size());
        router.tell("1");
        router.tell("2");
        router.tell("3");
        router.broadcast("all");
        system.tick();
        assertEquals(Arrays.asList("1", "3", "all"), a.seen);
        assertEquals(Arrays.asList("2", "all"), b.seen);
    }

    @Test
    void fifoMailboxUnit() {
        FifoMailbox<String> mailbox = new FifoMailbox<>();
        assertTrue(mailbox.isEmpty());
        assertNull(mailbox.poll());
        mailbox.offer("a");
        mailbox.offer("b");
        assertEquals(2, mailbox.size());
        assertEquals("a", mailbox.poll());
        mailbox.clear();
        assertTrue(mailbox.isEmpty());
        assertEquals(0, mailbox.size());
    }

    @Test
    void priorityMailboxOrdersByPriorityThenArrival() {
        PriorityMailbox<String> mailbox =
                new PriorityMailbox<>(Comparator.comparingInt(String::length));
        mailbox.offer("bb");
        mailbox.offer("a");
        mailbox.offer("cc");
        mailbox.offer("ddd");
        assertEquals(4, mailbox.size());
        assertEquals("ddd", mailbox.poll());
        assertEquals("bb", mailbox.poll()); // tie with cc: arrival order
        assertEquals("cc", mailbox.poll());
        assertEquals("a", mailbox.poll());
        assertTrue(mailbox.isEmpty());
    }

    @Test
    void priorityActorProcessesHighPriorityFirst() {
        ActorSystemImpl system = new ActorSystemImpl();
        List<Integer> seen = new ArrayList<>();
        PriorityActor<Integer> actor = new PriorityActor<Integer>(
                "p", Comparator.naturalOrder()) {
            @Override
            protected void receive(Integer message) {
                seen.add(message);
            }
        };
        ActorRef<Integer> ref = system.spawn(actor);
        ref.tell(1);
        ref.tell(3);
        ref.tell(2);
        system.tick();
        assertEquals(Arrays.asList(3, 2, 1), seen);
    }

    @Test
    void customMailboxCanBeSwappedBeforeSpawn() {
        ActorSystemImpl system = new ActorSystemImpl();
        Recorder recorder = new Recorder("r");
        recorder.setMailbox(new PriorityMailbox<>(Comparator.comparingInt(String::length)));
        system.spawn(recorder);
        recorder.ref().tell("a");
        recorder.ref().tell("ccc");
        recorder.ref().tell("bb");
        system.tick();
        assertEquals(Arrays.asList("ccc", "bb", "a"), recorder.seen);
    }

    @Test
    void metricsSnapshot() {
        Recorder recorder = new Recorder("metrics-worker");
        Actors.spawn(recorder);
        recorder.ref().tell("a");
        Actors.tick();
        Map<String, String> snapshot = ActorMetrics.snapshot();
        assertTrue(snapshot.containsKey("metrics-worker"));
        assertTrue(snapshot.get("metrics-worker").contains("processed=1"));
        assertTrue(snapshot.get("metrics-worker").contains("pending=0"));

        Actor<String> stopper = new Actor<String>("stopper") {
            @Override
            protected SupervisionStrategy supervisionStrategy() {
                return SupervisionStrategy.STOP;
            }

            @Override
            protected void receive(String message) {
                throw new RuntimeException("boom");
            }
        };
        Actors.spawn(stopper);
        stopper.ref().tell("boom");
        Actors.tick();
        assertTrue(ActorMetrics.snapshot().get("stopper").contains("STOPPED"));
    }

    @Test
    void deadLetterFields() {
        DeadLetter letter = new DeadLetter("shooter", "spin", "actor stopped");
        assertEquals("shooter", letter.recipient);
        assertEquals("spin", letter.message);
        assertEquals("actor stopped", letter.reason);
        assertTrue(letter.timestampMs > 0);
        assertTrue(letter.toString().contains("shooter"));
        assertTrue(letter.toString().contains("actor stopped"));
    }

    @Test
    void askHandleUnit() throws Exception {
        AskHandle<String> handle = new AskHandle<>();
        assertFalse(handle.isDone());
        assertNull(handle.get());
        assertFalse(handle.isTimedOut());
        handle.withTimeout(10_000);
        assertFalse(handle.isTimedOut());
        handle.complete("reply");
        assertTrue(handle.isDone());
        assertEquals("reply", handle.get());
        assertFalse(handle.isTimedOut());

        AskHandle<String> late = new AskHandle<String>().withTimeout(0);
        Thread.sleep(5);
        assertTrue(late.isTimedOut());
        late.complete("too late");
        assertFalse(late.isTimedOut()); // done beats deadline
    }

    @Test
    void timerHandleUnit() {
        TimerHandle handle = new TimerHandle();
        assertFalse(handle.isCancelled());
        handle.cancel();
        assertTrue(handle.isCancelled());
    }

    @Test
    void logSinkReceivesAndCanBeCleared() {
        List<String> logs = new ArrayList<>();
        Logger.enableType(LogType.ACTORS);
        Logger.attachSink((caption, message) -> logs.add(caption + ": " + message));
        Logger.info(LogType.ACTORS, "actors", "hello");
        assertEquals(Arrays.asList("actors: hello"), logs);
        Logger.reset();
        Logger.info(LogType.ACTORS, "actors", "dropped");
        assertEquals(1, logs.size());
    }
}
