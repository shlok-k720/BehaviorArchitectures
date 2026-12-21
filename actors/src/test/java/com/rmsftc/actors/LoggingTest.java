package com.rmsftc.actors;

import com.rmsftc.actors.core.Actor;
import com.rmsftc.actors.core.ActorSystemImpl;
import com.rmsftc.utils.logger.LogLevel;
import com.rmsftc.utils.logger.Logger;
import com.rmsftc.actors.logging.LogType;
import com.rmsftc.actors.routing.Router;
import com.rmsftc.actors.supervision.SupervisionStrategy;
import com.rmsftc.actors.supervision.Supervisor;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import java.util.ArrayList;
import java.util.List;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Typed logging: spawn/start/stop/reset, supervision decisions,
 * supervisor restarts, and dropped router messages are visible; quiet
 * drops INFO but never WARN/ERROR.
 */
class LoggingTest {

    static class Worker extends Actor<String> {
        SupervisionStrategy strategy = SupervisionStrategy.RESUME;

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
        }
    }

    private final List<String> events = new ArrayList<>();
    private final List<LogLevel> levels = new ArrayList<>();

    @BeforeEach
    void capture() {
        Logger.reset();
        Logger.setEnabledTypes(LogType.ACTORS);
        Logger.attachSink((type, level, caption, message) -> {
            assertEquals(LogType.ACTORS, type);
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
    void spawnStartStopRespawnAndResetAreLogged() {
        ActorSystemImpl system = new ActorSystemImpl();
        Worker worker = new Worker("worker");
        system.spawn(worker);
        system.tick();
        system.stop(worker);
        system.spawn(worker);
        system.reset();

        assertTrue(anyMessage("worker spawned"));
        assertTrue(anyMessage("worker started"));
        assertTrue(anyMessage("worker stopped"));
        assertTrue(anyMessage("worker respawned"));
        assertTrue(anyMessage("reset: stopping 1 actor(s)"));
    }

    @Test
    void handlerFailureLogsErrorAndSupervisionDecision() {
        ActorSystemImpl system = new ActorSystemImpl();
        Worker worker = new Worker("worker");
        worker.strategy = SupervisionStrategy.RESTART;
        system.spawn(worker);
        worker.ref().tell("boom");
        system.tick();

        assertTrue(anyMessage("worker handler threw"));
        assertTrue(anyMessage("worker supervision: RESTART"));
        assertTrue(levels.contains(LogLevel.ERROR));
        assertTrue(levels.contains(LogLevel.WARN));
    }

    @Test
    void supervisorRestartAndReplaceAreLogged() {
        ActorSystemImpl system = new ActorSystemImpl();
        Supervisor<String> supervisor = Supervisor.create("robot");
        supervisor.supervise("shooter", () -> new Worker("shooter"));
        system.spawn(supervisor);
        system.tick();

        supervisor.restart("shooter");
        system.tick();
        assertTrue(anyMessage("restarting child 'shooter' (restart 1)"));

        supervisor.supervise("shooter", () -> new Worker("shooter"));
        assertTrue(anyMessage("replacing child 'shooter'"));
        system.reset();
    }

    @Test
    void routerWithNoRouteesWarnsInsteadOfDroppingSilently() {
        Router<String> router = new Router<>();
        router.tell("lost");
        router.broadcast("also lost");
        assertEquals(2, events.stream()
                .filter(line -> line.contains("no routees")).count());
        assertTrue(levels.stream().allMatch(l -> l == LogLevel.WARN));
    }

    @Test
    void quietFilterDropsLifecycleInfoButNotDeadLetters() {
        Logger.setEnabledTypes();
        ActorSystemImpl system = new ActorSystemImpl();
        Worker worker = new Worker("worker");
        system.spawn(worker);
        system.tick();
        system.stop(worker);
        worker.ref().tell("lost");

        assertTrue(events.stream().noneMatch(line ->
                line.startsWith("worker spawned")
                        || line.startsWith("worker started")
                        || line.startsWith("worker stopped")), events.toString());
        assertTrue(anyMessage("dead letter to worker"));
    }
}
