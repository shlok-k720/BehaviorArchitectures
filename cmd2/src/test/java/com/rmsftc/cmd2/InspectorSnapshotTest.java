package com.rmsftc.cmd2;

import com.rmsftc.cmd2.behavior.BlockedBehavior;
import com.rmsftc.cmd2.behavior.CommandLifecycle;
import com.rmsftc.cmd2.behavior.InterruptionBehavior;
import com.rmsftc.cmd2.frp.Stream;
import com.rmsftc.cmd2.frp.Streams;
import com.rmsftc.cmd2.inspect.CommandSnapshot;
import com.rmsftc.cmd2.inspect.SchedulerSnapshot;
import com.rmsftc.cmd2.requirements.Subsystem;
import com.rmsftc.cmd2.requirements.Token;
import com.rmsftc.cmd2.scheduler.StreamScheduler;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;

import static com.rmsftc.cmd2.TestCommands.recording;
import static com.rmsftc.cmd2.TestCommands.token;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class InspectorSnapshotTest {

    @Test
    void emptySchedulerSnapshotsEmpty() {
        SchedulerSnapshot snap = new StreamScheduler().snapshot();
        assertEquals("StreamScheduler", snap.getSchedulerType());
        assertTrue(snap.getRunning().isEmpty());
        assertTrue(snap.getQueued().isEmpty());
        assertTrue(snap.getSuspended().isEmpty());
        assertTrue(snap.getRequirements().isEmpty());
        assertTrue(snap.getConflicts().isEmpty());
        assertEquals(0, snap.getFinishedCount());
    }

    @Test
    void runningCommandHolderAndStreamValueAreShown() {
        StreamScheduler scheduler = new StreamScheduler();
        Token arm = token("arm");
        AtomicInteger angle = new AtomicInteger(42);
        Stream<Integer> stream = Streams.source(angle::get)
                .withName("armAngle")
                .requiring(arm);
        scheduler.schedule(stream);

        SchedulerSnapshot snap = scheduler.snapshot();
        assertEquals(1, snap.getRunning().size());
        CommandSnapshot command = snap.getRunning().get(0);
        assertEquals("armAngle", command.getName());
        assertEquals(CommandLifecycle.RUNNING, command.getLifecycle());
        assertTrue(command.isStream());
        assertEquals("42", command.getValue());
        assertEquals(1, snap.getRequirements().size());
        assertEquals("arm", snap.getRequirements().get(0).getToken());
        assertEquals("armAngle", snap.getRequirements().get(0).getHolder());
        assertTrue(snap.getConflicts().isEmpty());

        // The value is live across ticks (streams memoize within a tick,
        // so a snapshot shows the value the current tick computed).
        angle.set(7);
        Streams.tick();
        assertEquals("7", scheduler.snapshot().getRunning().get(0).getValue());
    }

    @Test
    void queuedWaiterMakesAVisibleConflict() {
        StreamScheduler scheduler = new StreamScheduler();
        Token arm = token("arm");
        TestCommands.Recording holder = recording("holder", arm);
        holder.withPriority(5);
        scheduler.schedule(holder);
        TestCommands.Recording waiter = recording("waiter", arm);
        waiter.withBlockedBehavior(BlockedBehavior.QUEUE);
        scheduler.schedule(waiter);

        SchedulerSnapshot snap = scheduler.snapshot();
        assertEquals(1, snap.getQueued().size());
        assertEquals("waiter", snap.getQueued().get(0).getName());
        assertEquals(CommandLifecycle.QUEUED, snap.getQueued().get(0).getLifecycle());
        assertFalse(snap.getQueued().get(0).isStream());
        assertNull(snap.getQueued().get(0).getValue());
        assertEquals(1, snap.getConflicts().size());
        assertEquals("arm", snap.getConflicts().get(0).getToken());
        assertEquals("holder", snap.getConflicts().get(0).getHolder());
        assertEquals(1, snap.getConflicts().get(0).getWaiters().size());
        assertEquals("waiter", snap.getConflicts().get(0).getWaiters().get(0));
    }

    @Test
    void suspendedCommandIsShownAsSuspendedWaiter() {
        StreamScheduler scheduler = new StreamScheduler();
        Token lift = token("lift");
        TestCommands.Recording victim = recording("victim", lift);
        victim.withInterruptionBehavior(InterruptionBehavior.SUSPEND_SELF);
        scheduler.schedule(victim);
        scheduler.schedule(recording("taker", lift));

        SchedulerSnapshot snap = scheduler.snapshot();
        assertEquals(1, snap.getRunning().size());
        assertEquals("taker", snap.getRunning().get(0).getName());
        assertEquals(1, snap.getSuspended().size());
        assertEquals("victim", snap.getSuspended().get(0).getName());
        assertEquals(InterruptionBehavior.SUSPEND_SELF,
                snap.getSuspended().get(0).getInterruptionBehavior());
        assertEquals(1, snap.getConflicts().size());
    }

    @Test
    void subsystemsAndFinishedCountAreShown() {
        StreamScheduler scheduler = new StreamScheduler();
        Subsystem intake = new Subsystem("intake") {
        };
        intake.setDefaultCommand(recording("intakeIdle", intake));
        // Registering discovers the subsystem; schedule something on it too.
        scheduler.registerSubsystem(intake);
        TestCommands.Recording quick = recording("quick", token("claw")).finishesAfter(1);
        scheduler.schedule(quick);
        scheduler.execute();

        SchedulerSnapshot snap = scheduler.snapshot();
        assertEquals(1, snap.getSubsystems().size());
        assertEquals("intake", snap.getSubsystems().get(0).getName());
        assertEquals("intakeIdle", snap.getSubsystems().get(0).getDefaultCommand());
        assertTrue(snap.getFinishedCount() >= 1);
    }

    @Test
    void throwingStreamValueDoesNotFailTheSnapshot() {
        StreamScheduler scheduler = new StreamScheduler();
        Stream<Integer> bad = Streams.<Integer>source(() -> {
            throw new IllegalStateException("sensor unplugged");
        }).withName("badSensor");
        scheduler.schedule(bad);

        SchedulerSnapshot snap = scheduler.snapshot();
        assertEquals(1, snap.getRunning().size());
        assertEquals("<error: IllegalStateException>",
                snap.getRunning().get(0).getValue());
    }

    @Test
    void snapshotDoesNotTick() {
        StreamScheduler scheduler = new StreamScheduler();
        TestCommands.Recording command = recording("a", token("arm"));
        scheduler.schedule(command);
        scheduler.snapshot();
        scheduler.snapshot();
        assertEquals(0, command.loopCount);
        assertEquals(CommandLifecycle.RUNNING, scheduler.getLifecycle(command));
    }
}
