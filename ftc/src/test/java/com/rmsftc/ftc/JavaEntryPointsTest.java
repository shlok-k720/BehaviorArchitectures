package com.rmsftc.ftc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.qualcomm.robotcore.hardware.Gamepad;
import com.rmsftc.bttree.NodeStatus;
import com.rmsftc.bttree.nodes.ReactiveSelectorNode;
import com.rmsftc.cmd1.cmd.CommandBase;
import com.rmsftc.cmd1.cmd.Commands;
import com.rmsftc.cmd1.scheduler.Scheduler;
import com.rmsftc.cmd1.scheduler.SchedulerImpl;
import com.rmsftc.cmd2.frp.Streams;
import com.rmsftc.fsm.State;
import com.rmsftc.fsm.StateMachine;
import com.rmsftc.utils.blackboard.Blackboard;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * The Java entry points, written the way Java OpMode code writes them:
 * plain-name lambdas on the manager and builders. This file compiling at
 * all is most of the test — before the user-API pass,
 * {@code manager.tree(b -> ...)} and {@code manager.stateMachine(b -> ...)}
 * did not exist from Java (only {@code jTree}/{@code jStateMachine}), and
 * {@code manager.commands(b -> ...)} was ambiguous.
 */
// ArchitectureManager is deprecated for OpMode code (use
// ArchitecturalOpMode delegates); these tests exercise it directly.
@SuppressWarnings("deprecation")
class JavaEntryPointsTest {

    @AfterEach
    void tearDown() {
        new ArchitectureManager().invalidateAll();
    }

    @Test
    void managerTreeLambdaBindsFromJava() {
        ArchitectureManager manager = new ArchitectureManager();
        AtomicInteger ticks = new AtomicInteger();
        ReactiveSelectorNode tree = manager.tree(b -> b
                .action("count", () -> {
                    ticks.incrementAndGet();
                    return NodeStatus.SUCCESS;
                }));
        assertNotNull(tree);
        assertEquals(1, manager.trees().size());
        manager.tickAll();
        assertEquals(1, ticks.get());
    }

    @Test
    void managerStateMachineLambdaBindsFromJava() {
        ArchitectureManager manager = new ArchitectureManager();
        AtomicInteger runs = new AtomicInteger();
        StateMachine machine = manager.stateMachine(b -> b
                .instant("go", runs::incrementAndGet)
                .waitMs("wait", 0)
                .initial("go"));
        assertEquals(1, manager.machines().size());
        manager.startAll();
        manager.tickAll();
        assertEquals(1, runs.get());
        assertNotNull(machine);
    }

    @Test
    void managerCommandsLambdaIsUnambiguousFromJava() {
        ArchitectureManager manager = new ArchitectureManager();
        AtomicInteger runs = new AtomicInteger();
        CommandBase cmd = manager.commands(b -> b
                .runOnce(runs::incrementAndGet, "intake")
                .waitMs(0)
                .runOnce(runs::incrementAndGet, "shooter"));
        assertNotNull(cmd);
        for (int i = 0; i < 10 && runs.get() < 2; i++) {
            manager.tickAll();
        }
        assertEquals(2, runs.get());
    }

    @Test
    void standaloneCommandsBuildFromJavaWithoutRunningDuringConfiguration() {
        AtomicInteger runs = new AtomicInteger();
        CommandBase cmd = CommandsBuilder.build(b -> b
                .runOnce(runs::incrementAndGet, "intake")
                .parallel(p -> p
                        .runOnce(runs::incrementAndGet, "shooter")
                        .runOnce(runs::incrementAndGet, "drive"))
                .defer(() -> Commands.runOnce(runs::incrementAndGet, "claw"), "claw"));

        assertEquals(0, runs.get());
        assertEquals(4, cmd.getRequirements().size());
        assertFalse(cmd.execute());
        assertEquals(4, runs.get());
    }

    @Test
    void commandsBuilderNestedGroupsBindFromJava() {
        AtomicInteger runs = new AtomicInteger();
        CommandBase cmd = new CommandsBuilder()
                .sequence(b -> b.runOnce(runs::incrementAndGet))
                .parallel(b -> b.runOnce(runs::incrementAndGet))
                .race(b -> b.runOnce(runs::incrementAndGet))
                .either(() -> true,
                        b -> b.runOnce(runs::incrementAndGet),
                        b -> b.runOnce(() -> runs.addAndGet(100)))
                .deadline(Commands.waitUntil(() -> false), b -> b.runOnce(runs::incrementAndGet))
                .build();
        // Drive inline (bounded): the deadline step never finishes, so
        // stop once every branch has run once.
        for (int i = 0; i < 20 && runs.get() < 5; i++) {
            cmd.execute();
        }
        cmd.invalidate();
        assertEquals(5, runs.get());
    }

    @Test
    void kotlinTreeBuilderBindsFromJava() {
        Blackboard board = new Blackboard();
        AtomicInteger ticks = new AtomicInteger();
        ReactiveSelectorNode tree = Trees.KotlinBuilder.rootTree(board, root -> root
                .sequence("all", seq -> seq
                        .condition("ready", () -> true)
                        .action("count", () -> {
                            ticks.incrementAndGet();
                            return NodeStatus.SUCCESS;
                        })
                        .action("again", () -> {
                            ticks.incrementAndGet();
                            return NodeStatus.SUCCESS;
                        })));
        tree.tick();
        assertEquals(2, ticks.get());
    }

    @Test
    void javaTreeBuilderSelectorAlias() {
        ArchitectureManager manager = new ArchitectureManager();
        AtomicInteger ticks = new AtomicInteger();
        manager.tree(b -> b.selector("pick", sel -> sel
                .action("count", () -> {
                    ticks.incrementAndGet();
                    return NodeStatus.SUCCESS;
                })));
        manager.tickAll();
        assertEquals(1, ticks.get());
    }

    @Test
    void fsmJavaBuilderCaseDslAndNameSteps() {
        AtomicInteger runs = new AtomicInteger();
        StateMachine machine = StateMachines.JavaBuilder.stateMachine(b -> b
                .addCase("intake", c -> c.onExecute(dsl -> {
                    runs.incrementAndGet();
                    dsl.transitionTo("shoot");
                }))
                .instant("shoot", runs::incrementAndGet)
                .initial("intake"));
        machine.start();
        machine.update();
        machine.update();
        assertEquals(2, runs.get());
        assertTrue(machine.isFinished());
    }

    @Test
    void gamepadTriggersJavaStyle() {
        ArchitectureManager manager = new ArchitectureManager();
        Gamepad gamepad = new Gamepad();
        AtomicInteger presses = new AtomicInteger();
        manager.gamepadTriggers(gamepad).getA()
                .onTrue(Commands.runOnce(presses::incrementAndGet));
        manager.tickAll();
        assertEquals(0, presses.get());
        gamepad.a = true;
        manager.tickAll();
        assertEquals(1, presses.get());
        // Same instance back for the same gamepad.
        assertSame(manager.gamepadTriggers(gamepad), manager.gamepadTriggers(gamepad));
    }

    @Test
    void gamepadStreamTriggersJavaStyle() {
        ArchitectureManager manager = new ArchitectureManager();
        Gamepad gamepad = new Gamepad();
        AtomicInteger presses = new AtomicInteger();
        manager.gamepadStreamTriggers(gamepad).getB()
                .onTrue(Streams.runOnce(presses::incrementAndGet));
        gamepad.b = true;
        manager.tickAll();
        manager.tickAll();
        assertEquals(1, presses.get());
    }

    @Test
    void noArgBuildHookRunsThroughBuildManager() {
        AtomicInteger builds = new AtomicInteger();
        ArchitecturalOpMode opMode = new ArchitecturalOpMode() {
            @Override
            protected void build() {
                builds.incrementAndGet();
                manager.commands(b -> b.runOnce(() -> { }));
            }
        };
        opMode.build(opMode.manager);
        assertEquals(1, builds.get());
        assertFalse(opMode.manager.trees().size() > 0);
    }

    @Test
    void opModeGamepadHelpersUseOpModeGamepads() {
        ArchitecturalOpMode opMode = new ArchitecturalOpMode() {
            @Override
            protected void build() {
            }
        };
        opMode.gamepad1 = new Gamepad();
        opMode.gamepad2 = new Gamepad();
        assertNotNull(opMode.gamepad1Triggers().getA());
        assertNotNull(opMode.gamepad2Triggers().getA());
        assertNotNull(opMode.gamepad1StreamTriggers().getA());
        assertNotNull(opMode.gamepad2StreamTriggers().getA());
        assertSame(opMode.gamepad1Triggers(), opMode.gamepad1Triggers());
    }

    @Test
    void converterBridgesFromJava() {
        AtomicInteger runs = new AtomicInteger();
        // cmd1 -> cmd2 stream
        assertTrue(ArchitectureConverter
                .toStream(Commands.runOnce(runs::incrementAndGet))
                .execute());
        assertEquals(1, runs.get());
        // cmd2 -> cmd1 command
        CommandBase wrapped = ArchitectureConverter
                .toCommand(Streams.runOnce(runs::incrementAndGet));
        assertFalse(wrapped.execute());
        assertEquals(2, runs.get());
        // State.of still reachable for case conversion
        assertNotNull(ArchitectureConverter.toCase(
                Commands.none(), State.of("done")));
    }

    @Test
    void loggingOptInBindsFromJava() {
        ArchitectureManager manager = new ArchitectureManager();
        RecordingTelemetry telemetry = new RecordingTelemetry();
        // Quiet by default, then opt types in: both forms bind from Java.
        assertNotNull(manager.enableLogging(telemetry));
        assertNotNull(manager.enableLogging(
                telemetry, BAType.CMD2, BAType.GOAP));
        manager.wireLogging();
        manager.wireLogging(BAType.FSM);
        // Faults, crash capture, session, loop stats: Java forms.
        manager.wireFaults();
        Faults.reset();
        assertEquals("faults: none", Faults.telemetryLine());
        Faults.raise(BAFault.GOAP_NO_PLAN, "no plan for goal score");
        assertTrue(Faults.isActive(BAFault.GOAP_NO_PLAN));
        assertEquals(1L, Faults.count(BAFault.GOAP_NO_PLAN));
        assertTrue(Faults.telemetryLine().contains("GOAP_NO_PLAN x1"));
        Faults.clear(BAFault.GOAP_NO_PLAN);
        assertFalse(Faults.isActive(BAFault.GOAP_NO_PLAN));
        Faults.reset();
        assertNotNull(manager.enableLogging(telemetry, true, BAType.CMD1));
        assertTrue(CrashCapture.isInstalled());
        CrashCapture.uninstall();
        assertFalse(CrashCapture.isInstalled());
        assertTrue(manager.logSessionHeader("JavaSim")
                .contains("opMode=JavaSim"));
        assertTrue(manager.sessionLogFileName("JavaSim")
                .endsWith("_JavaSim.log"));
        manager.setLoopOverrunThresholdMs(25);
        assertEquals(25L, manager.loopOverrunThresholdMs());
        manager.tickAll();
        assertTrue(manager.lastLoopTimeMs() >= 0.0);
        assertEquals(0L, manager.loopOverrunCount());
        manager.resetLoopStats();
        // Module logging from Java: modules log straight to Logger
        // under their own LogType; BAType mirrors it for filtering.
        com.rmsftc.utils.logger.Logger.enableType(
                com.rmsftc.cmd1.logging.LogType.CMD1);
        assertTrue(BAType.CMD1.moduleType()
                == com.rmsftc.cmd1.logging.LogType.CMD1);
        com.rmsftc.cmd2.logging.Faults.setSink(
                new com.rmsftc.cmd2.logging.Faults.Sink() {
                    @Override
                    public void raise(
                            com.rmsftc.cmd2.logging.Fault fault,
                            String detail) {
                    }

                    @Override
                    public void clear(
                            com.rmsftc.cmd2.logging.Fault fault) {
                    }
                });
        com.rmsftc.cmd2.logging.Faults.setSink(null);
        // Restore standalone defaults for other tests.
        manager.wireLogging();
        com.rmsftc.cmd1.logging.Faults.setSink(null);
        com.rmsftc.cmd2.logging.Faults.setSink(null);
        com.rmsftc.actors.logging.Faults.setSink(null);
        com.rmsftc.goap.logging.Faults.setSink(null);
        com.rmsftc.utils.logger.Logger.reset();
        // Opt-in FTCUtils daemons from Java: off by default, explicit
        // start/stop. (Dashboard start binds a port; not run in tests.)
        assertFalse(manager.daemonsRunning());
        manager.enableDaemons();
        assertTrue(manager.daemonsRunning());
        manager.stopDaemons();
        assertFalse(manager.daemonsRunning());
    }

    @Test
    void architecturalOpModeDelegatesBindFromJava() {
        AtomicInteger runs = new AtomicInteger();
        ArchitecturalOpMode opMode = new ArchitecturalOpMode() {
            @Override
            protected void build() {
                // Direct delegate methods: no manager field needed.
                tree(b -> b.action("score", () -> NodeStatus.SUCCESS));
                stateMachine(b -> b
                        .instant("go", runs::incrementAndGet)
                        .initial("go"));
                CommandBase cmd = commands(b -> b
                        .runOnce(runs::incrementAndGet, "intake"));
                assertTrue(scheduler().isScheduled(cmd));
                schedule(Commands.runOnce(runs::incrementAndGet));
                enableLogging(new RecordingTelemetry());
            }
        };
        opMode.build();
        assertEquals(1, opMode.trees().size());
        assertEquals(1, opMode.machines().size());
        assertSame(Scheduler.getInstance(), opMode.scheduler());
        assertNotNull(opMode.blackboard());
        opMode.startAll();
        opMode.tickAll();
        assertEquals(3, runs.get());
        opMode.invalidateAll();
    }

    @Test
    void schedulerIsInterfaceTypeAndStateIsIsolatedFromJava() {
        ArchitecturalOpMode opMode = new ArchitecturalOpMode() {
            @Override
            protected void build() {
            }
        };
        // scheduler() returns the Scheduler interface; cast for impl accessors.
        SchedulerImpl impl = (SchedulerImpl) opMode.scheduler();
        assertSame(Scheduler.getInstance(), impl);
        assertSame(opMode.blackboard(), impl.blackboard());
        assertTrue(impl.runningCommands().isEmpty());
        // The deprecated manager view shares the delegates' state.
        assertSame(opMode.blackboard(), opMode.manager.blackboard());
        assertSame(impl, opMode.manager.scheduler());

        // Board values do not survive invalidate/reset.
        opMode.blackboard().set("flag", "go");
        opMode.invalidateAll();
        assertNull(opMode.blackboard().getIfPresent("flag", String.class));

        // A second manager ticking while this OpMode holds the shared
        // runtimes fails fast instead of double-ticking.
        ArchitectureManager other = new ArchitectureManager();
        opMode.tickAll();
        assertThrows(IllegalStateException.class, other::tickAll);
        opMode.invalidateAll();
        other.tickAll();
        other.invalidateAll();
    }
}
