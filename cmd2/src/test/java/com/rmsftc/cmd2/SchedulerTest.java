package com.rmsftc.cmd2;

import com.rmsftc.cmd2.TestCommands.Recording;
import com.rmsftc.cmd2.behavior.BlockedBehavior;
import com.rmsftc.cmd2.behavior.CommandLifecycle;
import com.rmsftc.cmd2.behavior.ConflictBehavior;
import com.rmsftc.cmd2.behavior.EndCondition;
import com.rmsftc.cmd2.behavior.InterruptionBehavior;
import com.rmsftc.cmd2.behavior.ScheduleResult;
import com.rmsftc.cmd2.command.Command;
import com.rmsftc.cmd2.frp.Streams;
import com.rmsftc.cmd2.requirements.Subsystem;
import com.rmsftc.cmd2.requirements.Token;
import com.rmsftc.cmd2.scheduler.Scheduler;
import com.rmsftc.cmd2.scheduler.StreamScheduler;
import com.rmsftc.cmd2.trigger.Trigger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.concurrent.atomic.AtomicInteger;

import static com.rmsftc.cmd2.TestCommands.recording;
import static com.rmsftc.cmd2.TestCommands.token;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SchedulerTest {
    private StreamScheduler scheduler;
    private Token arm;
    private Token drive;

    @BeforeEach
    void setUp() {
        Scheduler.getInstance().reset();
        scheduler = new StreamScheduler();
        arm = token("arm");
        drive = token("drive");
    }

    private void ticks(int n) {
        for (int i = 0; i < n; i++) scheduler.execute();
    }

    @Test
    void runsAndFinishesNaturally() {
        Recording command = recording("a", arm).finishesAfter(2);
        assertEquals(ScheduleResult.SCHEDULED, scheduler.schedule(command));
        assertEquals(CommandLifecycle.RUNNING, scheduler.getLifecycle(command));
        ticks(1);
        assertEquals(CommandLifecycle.RUNNING, scheduler.getLifecycle(command));
        ticks(1);
        assertEquals(CommandLifecycle.FINISHED, scheduler.getLifecycle(command));
        assertEquals(1, command.initializeCount);
        assertEquals(2, command.loopCount);
        assertEquals(Collections.singletonList(EndCondition.NATURALLY), command.ends);
    }

    @Test
    void unknownIsNotFinished() {
        Recording never = recording("never", arm);
        assertEquals(CommandLifecycle.UNKNOWN, scheduler.getLifecycle(never));

        Recording holder = recording("holder", arm);
        holder.withInterruptionBehavior(InterruptionBehavior.CANCEL_INCOMING);
        scheduler.schedule(holder);
        Recording rejected = recording("rejected", arm);
        assertEquals(ScheduleResult.REJECTED, scheduler.schedule(rejected));
        assertEquals(CommandLifecycle.UNKNOWN, scheduler.getLifecycle(rejected));

        scheduler.cancel(holder);
        assertEquals(CommandLifecycle.FINISHED, scheduler.getLifecycle(holder));
    }

    @Test
    void alreadyRunningIsReportedAndNotDuplicated() {
        Recording command = recording("a", arm);
        scheduler.schedule(command);
        assertEquals(ScheduleResult.ALREADY_RUNNING, scheduler.schedule(command));
        ticks(1);
        assertEquals(1, command.initializeCount);
        assertEquals(1, command.loopCount);
    }

    @Test
    void composedCommandCannotBeScheduled() {
        Recording child = recording("child", arm);
        Streams.sequence(child);
        assertThrows(IllegalStateException.class, () -> scheduler.schedule(child));
    }

    @Test
    void overrideCancelsHolder() {
        Recording holder = recording("holder", arm);
        scheduler.schedule(holder);
        ticks(1);
        Recording incoming = recording("incoming", arm);
        assertEquals(ScheduleResult.SCHEDULED, scheduler.schedule(incoming));
        assertEquals(CommandLifecycle.FINISHED, scheduler.getLifecycle(holder));
        assertEquals(Collections.singletonList(EndCondition.INTERRUPTED), holder.ends);
        assertEquals(CommandLifecycle.RUNNING, scheduler.getLifecycle(incoming));
    }

    @Test
    void overrideSuspendsHolderThenResumesIt() {
        Recording holder = recording("holder", arm).finishesAfter(3);
        holder.withInterruptionBehavior(InterruptionBehavior.SUSPEND_SELF);
        scheduler.schedule(holder);
        ticks(1);
        Recording incoming = recording("incoming", arm).finishesAfter(1);
        scheduler.schedule(incoming);
        assertEquals(CommandLifecycle.SUSPENDED, scheduler.getLifecycle(holder));
        assertEquals(Collections.singletonList(EndCondition.SUSPENDED), holder.ends);

        ticks(1); // incoming runs and finishes; holder still suspended this tick
        assertEquals(CommandLifecycle.FINISHED, scheduler.getLifecycle(incoming));
        assertEquals(1, holder.loopCount);

        ticks(1); // holder resumes (no second initialize) and ticks
        assertEquals(1, holder.initializeCount);
        assertEquals(1, holder.resumeCount);
        assertEquals(2, holder.loopCount);

        ticks(1); // holder finishes
        assertEquals(CommandLifecycle.FINISHED, scheduler.getLifecycle(holder));
        assertEquals(2, holder.ends.size());
        assertEquals(EndCondition.NATURALLY, holder.ends.get(1));
    }

    @Test
    void cancelIncomingRejectsAndLeavesHolderUntouched() {
        Recording holder = recording("holder", arm);
        holder.withInterruptionBehavior(InterruptionBehavior.CANCEL_INCOMING);
        scheduler.schedule(holder);
        Recording incoming = recording("incoming", arm);
        assertEquals(ScheduleResult.REJECTED, scheduler.schedule(incoming));
        assertEquals(CommandLifecycle.RUNNING, scheduler.getLifecycle(holder));
        assertTrue(holder.ends.isEmpty());
    }

    @Test
    void partialOverrideDoesNotTouchAnyHolderWhenOneRejects() {
        Recording cancellable = recording("cancellable", arm);
        Recording immovable = recording("immovable", drive);
        immovable.withInterruptionBehavior(InterruptionBehavior.CANCEL_INCOMING);
        scheduler.schedule(cancellable);
        scheduler.schedule(immovable);
        ticks(1);

        Recording incoming = recording("incoming", arm, drive);
        assertEquals(ScheduleResult.REJECTED, scheduler.schedule(incoming));
        // The whole conflict set decides first: neither holder was ended.
        assertEquals(CommandLifecycle.RUNNING, scheduler.getLifecycle(cancellable));
        assertEquals(CommandLifecycle.RUNNING, scheduler.getLifecycle(immovable));
        assertTrue(cancellable.ends.isEmpty());
        assertTrue(immovable.ends.isEmpty());
        assertEquals(CommandLifecycle.UNKNOWN, scheduler.getLifecycle(incoming));
    }

    @Test
    void overrideAppliesToWholeConflictSet() {
        Recording a = recording("a", arm);
        Recording b = recording("b", drive);
        b.withInterruptionBehavior(InterruptionBehavior.SUSPEND_SELF);
        scheduler.schedule(a);
        scheduler.schedule(b);
        Recording incoming = recording("incoming", arm, drive).finishesAfter(1);
        assertEquals(ScheduleResult.SCHEDULED, scheduler.schedule(incoming));
        assertEquals(CommandLifecycle.FINISHED, scheduler.getLifecycle(a));
        assertEquals(CommandLifecycle.SUSPENDED, scheduler.getLifecycle(b));
        ticks(2);
        // b was suspended before its first tick, so it initializes
        // rather than resuming.
        assertEquals(1, b.initializeCount);
        assertEquals(0, b.resumeCount);
        assertEquals(CommandLifecycle.RUNNING, scheduler.getLifecycle(b));
    }

    @Test
    void conflictCancelRejectsWithoutTouchingHolder() {
        Recording holder = recording("holder", arm);
        scheduler.schedule(holder);
        Recording incoming = recording("incoming", arm);
        incoming.withConflictBehavior(ConflictBehavior.CANCEL);
        assertEquals(ScheduleResult.REJECTED, scheduler.schedule(incoming));
        assertTrue(holder.ends.isEmpty());
        assertEquals(CommandLifecycle.RUNNING, scheduler.getLifecycle(holder));
    }

    @Test
    void conflictQueueWaitsForHolder() {
        Recording holder = recording("holder", arm).finishesAfter(1);
        scheduler.schedule(holder);
        Recording incoming = recording("incoming", arm);
        incoming.withConflictBehavior(ConflictBehavior.QUEUE);
        assertEquals(ScheduleResult.QUEUED, scheduler.schedule(incoming));
        assertEquals(CommandLifecycle.QUEUED, scheduler.getLifecycle(incoming));
        assertTrue(holder.ends.isEmpty());

        ticks(1); // holder finishes; incoming promoted next tick
        assertEquals(0, incoming.loopCount);
        ticks(1);
        assertEquals(CommandLifecycle.RUNNING, scheduler.getLifecycle(incoming));
        assertEquals(1, incoming.initializeCount);
        assertEquals(1, incoming.loopCount);
    }

    @Test
    void higherPriorityHolderBlocksWithCancel() {
        Recording holder = recording("holder", arm);
        holder.withPriority(5);
        scheduler.schedule(holder);
        Recording incoming = recording("incoming", arm);
        incoming.withPriority(1);
        assertEquals(ScheduleResult.REJECTED, scheduler.schedule(incoming));
        assertTrue(holder.ends.isEmpty());
    }

    @Test
    void higherPriorityHolderBlocksWithQueue() {
        Recording holder = recording("holder", arm).finishesAfter(1);
        holder.withPriority(5);
        scheduler.schedule(holder);
        Recording incoming = recording("incoming", arm);
        incoming.withPriority(1);
        incoming.withBlockedBehavior(BlockedBehavior.QUEUE);
        // Blocked behavior wins over the default OVERRIDE conflict behavior.
        assertEquals(ScheduleResult.QUEUED, scheduler.schedule(incoming));
        assertTrue(holder.ends.isEmpty());
        ticks(2);
        assertEquals(CommandLifecycle.RUNNING, scheduler.getLifecycle(incoming));
    }

    @Test
    void blockedBehaviorTakesPrecedenceOverConflictQueue() {
        Recording holder = recording("holder", arm);
        holder.withPriority(5);
        scheduler.schedule(holder);
        Recording incoming = recording("incoming", arm);
        incoming.withConflictBehavior(ConflictBehavior.QUEUE);
        // Default blocked behavior is CANCEL, and the holder outranks it.
        assertEquals(ScheduleResult.REJECTED, scheduler.schedule(incoming));
    }

    @Test
    void lowerOrEqualPriorityHolderIsOverridden() {
        Recording holder = recording("holder", arm);
        holder.withPriority(1);
        scheduler.schedule(holder);
        Recording incoming = recording("incoming", arm);
        incoming.withPriority(5);
        assertEquals(ScheduleResult.SCHEDULED, scheduler.schedule(incoming));
        assertEquals(CommandLifecycle.FINISHED, scheduler.getLifecycle(holder));

        Recording equalHolder = recording("equal", drive);
        scheduler.schedule(equalHolder);
        Recording equalIncoming = recording("equalIncoming", drive);
        assertEquals(ScheduleResult.SCHEDULED, scheduler.schedule(equalIncoming));
        assertEquals(CommandLifecycle.FINISHED, scheduler.getLifecycle(equalHolder));
    }

    @Test
    void onlyOneConflictingQueuedCommandPromotesAtATime() {
        Recording holder = recording("holder", arm).finishesAfter(1);
        scheduler.schedule(holder);
        Recording first = recording("first", arm).finishesAfter(1);
        first.withConflictBehavior(ConflictBehavior.QUEUE);
        Recording second = recording("second", arm);
        second.withConflictBehavior(ConflictBehavior.QUEUE);
        scheduler.schedule(first);
        scheduler.schedule(second);

        ticks(2); // holder finishes, first promotes and finishes
        assertEquals(CommandLifecycle.FINISHED, scheduler.getLifecycle(first));
        assertEquals(CommandLifecycle.QUEUED, scheduler.getLifecycle(second));
        assertEquals(0, second.loopCount);
        ticks(1);
        assertEquals(CommandLifecycle.RUNNING, scheduler.getLifecycle(second));
    }

    @Test
    void suspendedPromotesBeforeLaterQueued() {
        Recording suspended = recording("suspended", arm);
        suspended.withInterruptionBehavior(InterruptionBehavior.SUSPEND_SELF);
        scheduler.schedule(suspended);
        ticks(1);
        Recording incoming = recording("incoming", arm).finishesAfter(1);
        scheduler.schedule(incoming);
        Recording queued = recording("queued", arm);
        queued.withConflictBehavior(ConflictBehavior.QUEUE);
        scheduler.schedule(queued);

        ticks(1); // incoming finishes
        ticks(1); // suspended (accepted first) resumes; queued still waits
        assertEquals(CommandLifecycle.RUNNING, scheduler.getLifecycle(suspended));
        assertEquals(1, suspended.resumeCount);
        assertEquals(CommandLifecycle.QUEUED, scheduler.getLifecycle(queued));
    }

    @Test
    void cancelRunningQueuedSuspendedAndUnknown() {
        Recording running = recording("running", arm);
        scheduler.schedule(running);
        scheduler.cancel(running);
        assertEquals(Collections.singletonList(EndCondition.INTERRUPTED), running.ends);
        assertEquals(CommandLifecycle.FINISHED, scheduler.getLifecycle(running));
        scheduler.cancel(running); // second cancel is a no-op
        assertEquals(1, running.ends.size());

        Recording holder = recording("holder", drive);
        scheduler.schedule(holder);
        Recording queued = recording("queued", drive);
        queued.withConflictBehavior(ConflictBehavior.QUEUE);
        scheduler.schedule(queued);
        scheduler.cancel(queued);
        assertTrue(queued.ends.isEmpty()); // never started, no end
        assertEquals(CommandLifecycle.FINISHED, scheduler.getLifecycle(queued));

        Recording suspended = recording("suspended", token("claw"));
        suspended.withInterruptionBehavior(InterruptionBehavior.SUSPEND_SELF);
        scheduler.schedule(suspended);
        scheduler.schedule(recording("overrider", token("claw")));
        assertEquals(CommandLifecycle.SUSPENDED, scheduler.getLifecycle(suspended));
        scheduler.cancel(suspended);
        // No second end() when cancelling a suspended command.
        assertEquals(Collections.singletonList(EndCondition.SUSPENDED), suspended.ends);
        assertEquals(CommandLifecycle.FINISHED, scheduler.getLifecycle(suspended));

        scheduler.cancel(recording("unknown")); // no-op, no throw
    }

    @Test
    void cancelAllEndsRunningOnlyOnce() {
        Recording a = recording("a", arm);
        Recording b = recording("b", drive);
        scheduler.schedule(a);
        scheduler.schedule(b);
        Recording queued = recording("queued", arm);
        queued.withConflictBehavior(ConflictBehavior.QUEUE);
        scheduler.schedule(queued);
        scheduler.cancelAll();
        assertEquals(1, a.ends.size());
        assertEquals(1, b.ends.size());
        assertTrue(queued.ends.isEmpty());
        assertEquals(CommandLifecycle.FINISHED, scheduler.getLifecycle(a));
    }

    @Test
    void resetClearsEntriesTriggersSubsystemsAndHistory() {
        AtomicInteger periodic = new AtomicInteger();
        Subsystem subsystem = new Subsystem("armSub") {
            @Override
            public void periodic() {
                periodic.incrementAndGet();
            }
        };
        scheduler.registerSubsystem(subsystem);
        AtomicInteger triggerPolls = new AtomicInteger();
        Trigger trigger = new Trigger(() -> {
            triggerPolls.incrementAndGet();
            return false;
        });
        scheduler.addTrigger(trigger);

        Recording suspended = recording("suspended", arm);
        suspended.withInterruptionBehavior(InterruptionBehavior.SUSPEND_SELF);
        scheduler.schedule(suspended);
        Recording running = recording("running", arm);
        scheduler.schedule(running);
        Recording queued = recording("queued", arm);
        queued.withConflictBehavior(ConflictBehavior.QUEUE);
        scheduler.schedule(queued);
        ticks(1);
        int pollsBeforeReset = triggerPolls.get();
        int periodicBeforeReset = periodic.get();

        scheduler.reset();
        assertEquals(Collections.singletonList(EndCondition.INTERRUPTED), running.ends);
        assertEquals(Collections.singletonList(EndCondition.SUSPENDED), suspended.ends);
        assertTrue(queued.ends.isEmpty());
        assertEquals(CommandLifecycle.UNKNOWN, scheduler.getLifecycle(running));
        assertEquals(CommandLifecycle.UNKNOWN, scheduler.getLifecycle(suspended));
        assertEquals(CommandLifecycle.UNKNOWN, scheduler.getLifecycle(queued));
        assertTrue(scheduler.getSubsystems().isEmpty());

        ticks(2);
        assertEquals(pollsBeforeReset, triggerPolls.get());
        assertEquals(periodicBeforeReset, periodic.get());
        assertEquals(1, running.loopCount);
    }

    @Test
    void resetOnSharedSchedulerClearsTriggers() {
        AtomicInteger polls = new AtomicInteger();
        new Trigger(() -> {
            polls.incrementAndGet();
            return false;
        });
        Scheduler.getInstance().execute();
        int before = polls.get();
        assertTrue(before > 0);
        Scheduler.getInstance().reset();
        Scheduler.getInstance().execute();
        assertEquals(before, polls.get());
    }

    @Test
    void ownerOfReportsRunningClaimant() {
        assertNull(scheduler.ownerOf(arm));
        Recording holder = recording("holder", arm);
        scheduler.schedule(holder);
        assertSame(holder, scheduler.ownerOf(arm));
        Recording queued = recording("queued", arm);
        queued.withConflictBehavior(ConflictBehavior.QUEUE);
        scheduler.schedule(queued);
        assertSame(holder, scheduler.ownerOf(arm));
        scheduler.cancel(holder);
        assertNull(scheduler.ownerOf(arm));
    }

    @Test
    void subsystemsDiscoveredOnlyForAcceptedCommands() {
        Subsystem subsystem = new Subsystem("shooter") {
        };
        Recording holder = recording("holder", arm);
        holder.withInterruptionBehavior(InterruptionBehavior.CANCEL_INCOMING);
        scheduler.schedule(holder);
        assertFalse(scheduler.getSubsystems().contains(subsystem));

        // Rejected because of arm; its subsystem must not be discovered.
        Recording rejected = recording("rejected", arm, subsystem);
        assertEquals(ScheduleResult.REJECTED, scheduler.schedule(rejected));
        assertFalse(scheduler.getSubsystems().contains(subsystem));

        scheduler.schedule(recording("accepted", subsystem));
        assertTrue(scheduler.getSubsystems().contains(subsystem));
    }

    @Test
    void defaultCommandStartsYieldsAndRestarts() {
        Subsystem subsystem = new Subsystem("intake") {
        };
        Recording defaultCommand = recording("default", subsystem);
        subsystem.setDefaultCommand(defaultCommand);
        // setDefaultCommand registers with the shared scheduler; also
        // register with this fresh one to test in isolation.
        scheduler.registerSubsystem(subsystem);
        ticks(1);
        assertEquals(CommandLifecycle.RUNNING, scheduler.getLifecycle(defaultCommand));
        assertEquals(1, defaultCommand.initializeCount);

        Recording other = recording("other", subsystem).finishesAfter(1);
        scheduler.schedule(other);
        assertEquals(CommandLifecycle.FINISHED, scheduler.getLifecycle(defaultCommand));
        ticks(1); // other finishes
        ticks(1); // default restarts
        assertEquals(CommandLifecycle.RUNNING, scheduler.getLifecycle(defaultCommand));
        assertEquals(2, defaultCommand.initializeCount);
    }

    @Test
    void schedulerTrustsExecuteReturnAndDoesNotPollDone() {
        AtomicInteger donePolls = new AtomicInteger();
        Command raw = new Command() {
            @Override
            public boolean execute() {
                return true;
            }

            @Override
            public boolean done() {
                donePolls.incrementAndGet();
                return true;
            }
        };
        scheduler.schedule(raw);
        ticks(1);
        assertEquals(CommandLifecycle.FINISHED, scheduler.getLifecycle(raw));
        assertEquals(0, donePolls.get());
    }

    @Test
    void rawCommandDoneTrueButExecuteFalseKeepsRunning() {
        AtomicInteger donePolls = new AtomicInteger();
        Command raw = new Command() {
            @Override
            public boolean execute() {
                return false;
            }

            @Override
            public boolean done() {
                donePolls.incrementAndGet();
                return true;
            }
        };
        scheduler.schedule(raw);
        ticks(2);
        assertEquals(CommandLifecycle.RUNNING, scheduler.getLifecycle(raw));
        assertEquals(0, donePolls.get());
    }

    @Test
    void commandBaseDonePolledOncePerTick() {
        Recording command = recording("a", arm).finishesAfter(3);
        scheduler.schedule(command);
        ticks(3);
        assertEquals(3, command.loopCount);
        assertEquals(3, command.donePollCount);
    }

    @Test
    void finishedCommandCanBeScheduledAgain() {
        Recording command = recording("a", arm).finishesAfter(1);
        scheduler.schedule(command);
        ticks(1);
        assertEquals(CommandLifecycle.FINISHED, scheduler.getLifecycle(command));
        assertEquals(ScheduleResult.SCHEDULED, scheduler.schedule(command));
        assertEquals(CommandLifecycle.RUNNING, scheduler.getLifecycle(command));
    }

    @Test
    void isScheduledReflectsLifecycle() {
        Recording command = recording("a", arm);
        assertFalse(command.isScheduled());
        command.schedule();
        assertTrue(command.isScheduled());
        Scheduler.getInstance().execute();
        assertTrue(command.isScheduled());
        command.cancel();
        assertFalse(command.isScheduled());
    }

    @Test
    void noopFinishesImmediately() {
        scheduler.schedule(Command.NOOP);
        ticks(1);
        assertEquals(CommandLifecycle.FINISHED, scheduler.getLifecycle(Command.NOOP));
    }

    @Test
    void commandDefaults() {
        Command lambda = () -> false;
        assertEquals("Command", lambda.getName());
        assertTrue(lambda.getRequirements().isEmpty());
        assertEquals(0, lambda.priority().getValue());
        assertEquals(InterruptionBehavior.CANCEL_SELF, lambda.getInterruptionBehavior());
        assertEquals(ConflictBehavior.OVERRIDE, lambda.getConflictBehavior());
        assertEquals(BlockedBehavior.CANCEL, lambda.getBlockedBehavior());
        assertFalse(lambda.done());
        lambda.initialize();
        lambda.resume();
        lambda.end(EndCondition.NATURALLY);
    }

    @Test
    void suspendedBeforeFirstTickInitializesOnResume() {
        Recording holder = recording("holder", arm);
        holder.withInterruptionBehavior(InterruptionBehavior.SUSPEND_SELF);
        scheduler.schedule(holder);
        Recording incoming = recording("incoming", arm).finishesAfter(1);
        scheduler.schedule(incoming); // holder suspended before ever ticking
        assertEquals(0, holder.initializeCount);
        ticks(2);
        assertEquals(1, holder.initializeCount);
        assertEquals(0, holder.resumeCount);
        assertEquals(1, holder.loopCount);
    }
}
