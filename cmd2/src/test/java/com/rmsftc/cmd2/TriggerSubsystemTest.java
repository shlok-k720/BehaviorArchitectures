package com.rmsftc.cmd2;

import com.rmsftc.utils.logger.Logger;
import com.rmsftc.cmd2.logging.LogType;
import com.rmsftc.cmd2.TestCommands.Recording;
import com.rmsftc.cmd2.behavior.BlockedBehavior;
import com.rmsftc.cmd2.behavior.CommandLifecycle;
import com.rmsftc.cmd2.behavior.ConflictBehavior;
import com.rmsftc.cmd2.behavior.EndCondition;
import com.rmsftc.cmd2.behavior.InterruptionBehavior;
import com.rmsftc.cmd2.behavior.ScheduleResult;
import com.rmsftc.cmd2.command.CommandBase;
import com.rmsftc.cmd2.command.CommandBuilder;
import com.rmsftc.cmd2.frp.Stream;
import com.rmsftc.cmd2.frp.Streams;
import com.rmsftc.cmd2.priority.Priority;
import com.rmsftc.cmd2.requirements.Subsystem;
import com.rmsftc.cmd2.requirements.Token;
import com.rmsftc.cmd2.scheduler.Scheduler;
import com.rmsftc.cmd2.trigger.Trigger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import static com.rmsftc.cmd2.TestCommands.recording;
import static com.rmsftc.cmd2.TestCommands.token;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TriggerSubsystemTest {
    private boolean[] on;

    @BeforeEach
    void setUp() {
        Scheduler.getInstance().reset();
        on = new boolean[]{false};
    }

    @AfterEach
    void tearDown() {
        Logger.reset();
        Scheduler.getInstance().reset();
    }

    private void ticks(int n) {
        for (int i = 0; i < n; i++) Scheduler.getInstance().execute();
    }

    @Test
    void onTrueFiresOnRisingEdgeOnly() {
        AtomicInteger fired = new AtomicInteger();
        new Trigger(() -> on[0]).onTrue(Streams.runOnce(fired::incrementAndGet));
        ticks(2);
        assertEquals(0, fired.get());
        on[0] = true;
        ticks(3);
        assertEquals(1, fired.get());
        on[0] = false;
        ticks(1);
        on[0] = true;
        ticks(2);
        // Same runOnce instance rescheduled after finishing.
        assertEquals(2, fired.get());
    }

    @Test
    void onFalseAndOnChange() {
        on[0] = true;
        AtomicInteger fell = new AtomicInteger();
        AtomicInteger changed = new AtomicInteger();
        Trigger trigger = new Trigger(() -> on[0]);
        trigger.onFalse(Streams.runOnce(fell::incrementAndGet));
        trigger.onChange(Streams.runOnce(changed::incrementAndGet));
        ticks(1);
        on[0] = false;
        ticks(2);
        assertEquals(1, fell.get());
        assertEquals(1, changed.get());
        on[0] = true;
        ticks(2);
        assertEquals(1, fell.get());
        assertEquals(2, changed.get());
    }

    @Test
    void whileTrueSchedulesAndCancels() {
        Recording command = recording("held");
        new Trigger(() -> on[0]).whileTrue(command);
        on[0] = true;
        ticks(2);
        assertEquals(CommandLifecycle.RUNNING,
                Scheduler.getInstance().getLifecycle(command));
        on[0] = false;
        ticks(1);
        assertEquals(CommandLifecycle.FINISHED,
                Scheduler.getInstance().getLifecycle(command));
        assertEquals(Collections.singletonList(EndCondition.INTERRUPTED), command.ends);
    }

    @Test
    void whileFalseSchedulesAndCancels() {
        on[0] = true;
        Recording command = recording("held");
        new Trigger(() -> on[0]).whileFalse(command);
        ticks(1);
        assertEquals(CommandLifecycle.UNKNOWN,
                Scheduler.getInstance().getLifecycle(command));
        on[0] = false;
        ticks(1);
        assertEquals(CommandLifecycle.RUNNING,
                Scheduler.getInstance().getLifecycle(command));
        on[0] = true;
        ticks(1);
        assertEquals(CommandLifecycle.FINISHED,
                Scheduler.getInstance().getLifecycle(command));
    }

    @Test
    void toggleOnTrueSchedulesUnknownThenCancels() {
        Recording command = recording("toggled");
        new Trigger(() -> on[0]).toggleOnTrue(command);
        on[0] = true;
        ticks(1);
        assertEquals(CommandLifecycle.RUNNING,
                Scheduler.getInstance().getLifecycle(command));
        on[0] = false;
        ticks(1);
        on[0] = true;
        ticks(1);
        assertEquals(CommandLifecycle.FINISHED,
                Scheduler.getInstance().getLifecycle(command));
        on[0] = false;
        ticks(1);
        on[0] = true;
        ticks(1);
        assertEquals(CommandLifecycle.RUNNING,
                Scheduler.getInstance().getLifecycle(command));
    }

    @Test
    void toggleOnFalse() {
        on[0] = true;
        Recording command = recording("toggled");
        new Trigger(() -> on[0]).toggleOnFalse(command);
        ticks(1);
        on[0] = false;
        ticks(1);
        assertEquals(CommandLifecycle.RUNNING,
                Scheduler.getInstance().getLifecycle(command));
        on[0] = true;
        ticks(1);
        on[0] = false;
        ticks(1);
        assertEquals(CommandLifecycle.FINISHED,
                Scheduler.getInstance().getLifecycle(command));
    }

    @Test
    void onTrueSupplierBuildsFreshEachRising() {
        AtomicInteger built = new AtomicInteger();
        AtomicInteger fired = new AtomicInteger();
        new Trigger(() -> on[0]).onTrue(() -> {
            built.incrementAndGet();
            return Streams.runOnce(fired::incrementAndGet);
        });
        on[0] = true;
        ticks(2);
        on[0] = false;
        ticks(1);
        on[0] = true;
        ticks(2);
        assertEquals(2, built.get());
        assertEquals(2, fired.get());
    }

    @Test
    void whileTrueContinuousSchedulesEveryTick() {
        AtomicInteger fired = new AtomicInteger();
        new Trigger(() -> on[0])
                .whileTrueContinuous(() -> Streams.runOnce(fired::incrementAndGet));
        on[0] = true;
        ticks(3);
        assertTrue(fired.get() >= 2);
        on[0] = false;
        int afterOff = fired.get();
        ticks(2);
        assertEquals(afterOff, fired.get());
    }

    @Test
    void multiPressNeedsPressesWithinWindow() {
        AtomicInteger fired = new AtomicInteger();
        new Trigger(() -> on[0]).multiPress(2, 60_000,
                Streams.runOnce(fired::incrementAndGet));
        on[0] = true;
        ticks(1);
        on[0] = false;
        ticks(1);
        assertEquals(0, fired.get());
        on[0] = true;
        ticks(2);
        assertEquals(1, fired.get());
    }

    @Test
    void andOrNegateDebounceGet() {
        boolean[] other = {true};
        Trigger a = new Trigger(() -> on[0]);
        Trigger b = new Trigger(() -> other[0]);
        assertFalse(a.get());
        assertFalse(a.and(b).get());
        assertTrue(a.or(b).get());
        assertTrue(a.negate().get());
        on[0] = true;
        assertTrue(a.and(b).get());
        assertFalse(a.negate().get());
        assertTrue(a.debounce(0).get());
        on[0] = false;
        assertFalse(a.debounce(0).get());
    }

    @Test
    void triggerFromStream() {
        AtomicInteger fired = new AtomicInteger();
        new Trigger(Streams.source(() -> on[0]))
                .onTrue(Streams.runOnce(fired::incrementAndGet));
        ticks(1);
        on[0] = true;
        ticks(2);
        assertEquals(1, fired.get());
    }

    @Test
    void subsystemBasicsAndDefaultStream() {
        AtomicInteger periodic = new AtomicInteger();
        Subsystem intake = new Subsystem("intake") {
            @Override
            public void periodic() {
                periodic.incrementAndGet();
            }
        };
        assertEquals("intake", intake.getName());
        assertEquals("intake", intake.get());
        Recording defaultCommand = recording("default", intake);
        intake.setDefaultCommand(defaultCommand);
        assertEquals(defaultCommand, intake.getDefaultCommand());
        ticks(2);
        assertEquals(CommandLifecycle.RUNNING,
                Scheduler.getInstance().getLifecycle(defaultCommand));
        assertTrue(periodic.get() >= 2);

        Scheduler.getInstance().reset();
        Subsystem shooter = new Subsystem("shooter") {
        };
        Stream<Boolean> defaultStream = Streams.idle();
        shooter.setDefaultStream(defaultStream);
        assertTrue(defaultStream.getRequirements().contains(shooter));
        ticks(1);
        assertEquals(CommandLifecycle.RUNNING,
                Scheduler.getInstance().getLifecycle(defaultStream));
    }

    @Test
    void subsystemStreamHelperRequiresSubsystem() {
        class Intake extends Subsystem {
            Intake() {
                super("intake2");
            }

            Stream<Integer> speed() {
                return stream(() -> 42);
            }
        }
        Intake intake = new Intake();
        Stream<Integer> speed = intake.speed();
        assertEquals(42, speed.get());
        assertTrue(speed.getRequirements().contains(intake));
    }

    @Test
    void tokenEqualityByName() {
        Token a = token("arm");
        Token b = token("arm");
        Token c = token("drive");
        assertEquals(a, b);
        assertEquals(a.hashCode(), b.hashCode());
        assertNotEquals(a, c);
        assertNotEquals(a, "arm");
        assertNotEquals(a, null);
        assertEquals("arm", a.get());
        assertEquals("arm", a.getName());
        Subsystem subsystem = new Subsystem("arm") {
        };
        assertEquals(a, subsystem);
    }

    @Test
    void priorityComparison() {
        assertEquals(0, Priority.defaultPriority().getValue());
        assertTrue(new Priority(5).compareTo(new Priority(1)) > 0);
        assertTrue(new Priority(1).compareTo(new Priority(5)) < 0);
        assertEquals(0, new Priority(2).compareTo(new Priority(2)));
    }

    @Test
    void logSinkReceivesAndClears() {
        List<String> messages = new ArrayList<>();
        Logger.info(LogType.CMD2, "cmd2", "dropped"); // no sink yet
        Logger.enableType(LogType.CMD2);
        Logger.attachSink((caption, message) -> messages.add(caption + ":" + message));
        Logger.info(LogType.CMD2, "cmd2", "hello");
        assertEquals(Collections.singletonList("cmd2:hello"), messages);
        Logger.reset();
        Logger.info(LogType.CMD2, "cmd2", "dropped again");
        assertEquals(1, messages.size());
    }

    @Test
    void behaviorEnums() {
        assertEquals(2, BlockedBehavior.values().length);
        assertEquals(3, ConflictBehavior.values().length);
        assertEquals(3, InterruptionBehavior.values().length);
        assertEquals(3, EndCondition.values().length);
        assertEquals(4, ScheduleResult.values().length);
        assertEquals(5, CommandLifecycle.values().length);
        assertEquals(CommandLifecycle.UNKNOWN,
                CommandLifecycle.valueOf("UNKNOWN"));
    }

    @Test
    void commandBuilderBuildsConfiguredCommand() {
        AtomicInteger inits = new AtomicInteger();
        AtomicInteger loops = new AtomicInteger();
        List<EndCondition> ends = new ArrayList<>();
        Token arm = token("arm");
        CommandBase command = new CommandBuilder()
                .setName("built")
                .onInit(inits::incrementAndGet)
                .onLoop(loops::incrementAndGet)
                .isDone(() -> loops.get() >= 2)
                .onStop(ends::add)
                .requiring(arm)
                .priority(4)
                .interruptionBehavior(InterruptionBehavior.SUSPEND_SELF)
                .conflictBehavior(ConflictBehavior.QUEUE)
                .blockedBehavior(BlockedBehavior.QUEUE)
                .build();
        assertEquals("built", command.getName());
        assertTrue(command.getRequirements().contains(arm));
        assertEquals(4, command.priority().getValue());
        assertEquals(InterruptionBehavior.SUSPEND_SELF,
                command.getInterruptionBehavior());
        command.schedule();
        ticks(2);
        assertEquals(1, inits.get());
        assertEquals(2, loops.get());
        assertEquals(Collections.singletonList(EndCondition.NATURALLY), ends);
    }

    @Test
    void commandBuilderDefaultsAndSetRequirements() {
        CommandBase command = new CommandBuilder()
                .requiring(new HashSet<>(Collections.singletonList(token("x"))))
                .build();
        assertTrue(command.getRequirements().contains(token("x")));
        command.schedule();
        ticks(1);
        assertEquals(CommandLifecycle.FINISHED,
                Scheduler.getInstance().getLifecycle(command));
    }

    @Test
    void commandBaseFluentConfiguration() {
        Recording command = recording("a");
        assertEquals("a", command.getName());
        command.withName("renamed");
        assertEquals("renamed", command.getName());
        command.withPriority(7)
                .withInterruptionBehavior(InterruptionBehavior.CANCEL_INCOMING)
                .withConflictBehavior(ConflictBehavior.CANCEL)
                .withBlockedBehavior(BlockedBehavior.QUEUE);
        assertEquals(7, command.priority().getValue());
        assertEquals(InterruptionBehavior.CANCEL_INCOMING,
                command.getInterruptionBehavior());
        assertEquals(ConflictBehavior.CANCEL, command.getConflictBehavior());
        assertEquals(BlockedBehavior.QUEUE, command.getBlockedBehavior());
        assertFalse(command.isScheduled());
    }
}
