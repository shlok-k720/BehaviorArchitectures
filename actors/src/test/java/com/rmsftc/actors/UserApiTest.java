package com.rmsftc.actors;

import com.rmsftc.actors.behavior.Behavior;
import com.rmsftc.actors.behavior.FunctionalActor;
import com.rmsftc.actors.core.Actor;
import com.rmsftc.actors.core.ActorRef;
import com.rmsftc.actors.core.ActorSystem;
import com.rmsftc.actors.core.ActorSystemImpl;
import com.rmsftc.actors.core.Actors;
import com.rmsftc.actors.mailbox.PriorityMailbox;
import com.rmsftc.actors.messaging.AskHandle;
import com.rmsftc.actors.routing.Router;
import com.rmsftc.actors.supervision.Supervisor;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Java-side user API: Runnable handlers, ask timeout, stop(ref), validation. */
class UserApiTest {
    abstract static class Msg {
        private Msg() {
        }

        static final class SpinUp extends Msg {
            final double velocity;

            SpinUp(double velocity) {
                this.velocity = velocity;
            }
        }

        static final class Stop extends Msg {
        }

        static final class Query extends Msg {
            final ActorRef<Integer> replyTo;

            Query(ActorRef<Integer> replyTo) {
                this.replyTo = replyTo;
            }
        }
    }

    @AfterEach
    void tearDown() {
        Actors.reset();
    }

    @Test
    void getInstanceIsTheSharedFacadeSystem() {
        assertSame(Actors.system(), ActorSystem.getInstance());
    }

    @Test
    void runnableAndConsumerHandlers() {
        List<String> seen = new ArrayList<>();
        ActorRef<Msg> ref = Actors.spawn("shooter", b -> b
                .on(Msg.SpinUp.class, msg -> seen.add("spin" + msg.velocity))
                .on(Msg.Stop.class, () -> seen.add("stop"))
                .otherwise(() -> seen.add("other")));
        ref.tell(new Msg.SpinUp(2800));
        ref.tell(new Msg.Stop());
        ref.tell(new Msg.Query(null));
        Actors.tick();
        assertEquals(Arrays.asList("spin2800.0", "stop", "other"), seen);
    }

    @Test
    void spawnFromBuiltBehaviorTable() {
        List<String> seen = new ArrayList<>();
        Behavior<Msg> table = Behavior.<Msg>create()
                .on(Msg.Stop.class, () -> seen.add("stop"));
        ActorRef<Msg> ref = Actors.spawn("table", table);
        ref.tell(new Msg.Stop());
        Actors.tick();
        assertEquals(Collections.singletonList("stop"), seen);
    }

    @Test
    void askWithTimeoutInOneCall() {
        ActorRef<Msg> ref = Actors.spawn("askable", b -> b
                .on(Msg.Query.class, (ctx, msg) -> msg.replyTo.tell(7)));
        AskHandle<Integer> handle = ref.ask(500, replyTo -> new Msg.Query(replyTo));
        Actors.tick();
        Actors.tick();
        assertTrue(handle.isDone());
        assertEquals(7, handle.get());
        assertFalse(handle.isTimedOut());
    }

    @Test
    void askNegativeTimeoutRejected() {
        ActorRef<Msg> ref = Actors.spawn("askable", b -> b
                .on(Msg.Stop.class, () -> {
                }));
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> ref.<Integer>ask(-1, replyTo -> new Msg.Query(replyTo)));
        assertTrue(error.getMessage().contains("timeoutMs"));
        assertTrue(error.getMessage().contains("-1"));
        assertTrue(error.getMessage().contains("500"));
    }

    @Test
    void actorsStopByRef() {
        List<String> seen = new ArrayList<>();
        ActorRef<Msg> ref = Actors.spawn("stoppable", b -> b
                .on(Msg.SpinUp.class, msg -> seen.add("spin")));
        Actors.stop(ref);
        ref.tell(new Msg.SpinUp(1));
        Actors.tick();
        assertTrue(seen.isEmpty());
        assertEquals(1, Actors.deadLetters().size());
    }

    @Test
    void systemStopByRef() {
        ActorSystemImpl system = new ActorSystemImpl();
        List<String> seen = new ArrayList<>();
        ActorRef<String> ref = system.spawn(FunctionalActor.of("rec",
                b -> b.on(String.class, msg -> seen.add(msg))));
        system.stop(ref);
        ref.tell("late");
        system.tick();
        assertTrue(seen.isEmpty());
    }

    @Test
    void requireChildNamesMissingAndKnown() {
        Supervisor<Msg> robot = Supervisor.create("robot");
        robot.supervise("shooter", b -> b.on(Msg.Stop.class, () -> {
        }));
        robot.supervise("intake", b -> b.on(Msg.Stop.class, () -> {
        }));
        assertEquals("shooter", robot.requireChild("shooter").getName());
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> robot.requireChild("shootr"));
        assertTrue(error.getMessage().contains("shootr"));
        assertTrue(error.getMessage().contains("shooter"));
        assertTrue(error.getMessage().contains("intake"));
    }

    @Test
    void unsuperviseStopsForgetsAndReports() {
        ActorSystemImpl system = new ActorSystemImpl();
        List<String> seen = new ArrayList<>();
        Supervisor<Msg> robot = Supervisor.create("robot");
        robot.supervise("shooter", b -> b.on(Msg.SpinUp.class, msg -> seen.add("spin")));
        system.spawn(robot);
        assertTrue(robot.unsupervise("shooter"));
        assertFalse(robot.unsupervise("shooter"));
        assertNull(robot.child("shooter"));
        robot.tell("shooter", new Msg.SpinUp(1));
        system.tick();
        system.tick();
        assertTrue(seen.isEmpty());
        assertEquals(0, robot.restarts());
        // Re-supervising the same name works after removal.
        robot.supervise("shooter", b -> b.on(Msg.SpinUp.class, msg -> seen.add("back")));
        robot.tell("shooter", new Msg.SpinUp(1));
        system.tick();
        system.tick();
        assertEquals(Collections.singletonList("back"), seen);
    }

    @Test
    void blankAndNullNamesRejected() {
        IllegalArgumentException blank = assertThrows(IllegalArgumentException.class,
                () -> Actors.spawn("  ", b -> b.on(Msg.Stop.class, () -> {
                })));
        assertTrue(blank.getMessage().contains("name"));
        assertTrue(blank.getMessage().contains("blank"));
        assertThrows(IllegalArgumentException.class,
                () -> Supervisor.create(null));
        assertThrows(IllegalArgumentException.class,
                () -> FunctionalActor.of("", b -> {
                }));
        Supervisor<Msg> robot = Supervisor.create("robot");
        assertThrows(IllegalArgumentException.class,
                () -> robot.supervise(" ", b -> {
                }));
        assertThrows(IllegalArgumentException.class,
                () -> robot.requireChild(""));
        assertThrows(IllegalArgumentException.class,
                () -> robot.unsupervise(null));
    }

    @Test
    void negativeBudgetAndTimeoutsRejected() {
        IllegalArgumentException budget = assertThrows(IllegalArgumentException.class,
                () -> Actors.setMessageBudget(-3));
        assertTrue(budget.getMessage().contains("budget"));
        assertTrue(budget.getMessage().contains("-3"));
        assertThrows(IllegalArgumentException.class,
                () -> new ActorSystemImpl().setMessageBudget(-1));
        IllegalArgumentException timeout = assertThrows(IllegalArgumentException.class,
                () -> new AskHandle<String>().withTimeout(-5));
        assertTrue(timeout.getMessage().contains("timeoutMs"));
        assertTrue(timeout.getMessage().contains("-5"));
    }

    @Test
    void negativeTimersRejected() {
        Actor<String> actor = new Actor<String>("timer") {
            @Override
            protected void receive(String message) {
            }
        };
        IllegalArgumentException delay = assertThrows(IllegalArgumentException.class,
                () -> actor.scheduleOnce(-1, "tick"));
        assertTrue(delay.getMessage().contains("delayMs"));
        IllegalArgumentException period = assertThrows(IllegalArgumentException.class,
                () -> actor.schedulePeriodic(0, "tick"));
        assertTrue(period.getMessage().contains("periodMs"));
        assertThrows(IllegalArgumentException.class,
                () -> actor.scheduleOnce(10, null));
    }

    @Test
    void nullMessagesAndHandlersRejected() {
        ActorRef<Msg> ref = Actors.spawn("shooter", b -> b
                .on(Msg.Stop.class, () -> {
                }));
        IllegalArgumentException tell = assertThrows(IllegalArgumentException.class,
                () -> ref.tell(null));
        assertTrue(tell.getMessage().contains("message"));
        assertThrows(IllegalArgumentException.class,
                () -> Behavior.<Msg>create().on(null, () -> {
                }));
        assertThrows(IllegalArgumentException.class,
                () -> Behavior.<Msg>create().on(Msg.Stop.class, (Runnable) null));
        assertThrows(IllegalArgumentException.class,
                () -> Actors.spawn((Actor<Msg>) null));
        assertThrows(IllegalArgumentException.class,
                () -> Actors.stop((ActorRef<?>) null));
        assertThrows(IllegalArgumentException.class,
                () -> new Router<Msg>().add(null));
        assertThrows(IllegalArgumentException.class,
                () -> new PriorityMailbox<Msg>(null));
    }

    @Test
    void askFactoryNullsRejected() {
        ActorRef<Msg> ref = Actors.spawn("askable", b -> b
                .on(Msg.Stop.class, () -> {
                }));
        assertThrows(IllegalArgumentException.class, () -> ref.ask(null));
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> ref.ask(replyTo -> null));
        assertTrue(error.getMessage().contains("messageFactory"));
    }

    @Test
    void supervisorNullMessageRejectedEagerly() {
        Supervisor<Msg> robot = Supervisor.create("robot");
        assertThrows(IllegalArgumentException.class, () -> robot.tell("shooter", null));
        assertThrows(IllegalArgumentException.class, () -> robot.broadcast(null));
        assertThrows(IllegalArgumentException.class, () -> robot.tell(" ", new Msg.Stop()));
    }
}
