package com.rmsftc.cmd2;

import com.rmsftc.cmd2.TestCommands.Recording;
import com.rmsftc.cmd2.behavior.CommandLifecycle;
import com.rmsftc.cmd2.behavior.EndCondition;
import com.rmsftc.cmd2.behavior.InterruptionBehavior;
import com.rmsftc.cmd2.command.Command;
import com.rmsftc.cmd2.frp.Stream;
import com.rmsftc.cmd2.frp.Streams;
import com.rmsftc.cmd2.frp.decorators.CallbackStream;
import com.rmsftc.cmd2.frp.decorators.PerpetualStream;
import com.rmsftc.cmd2.frp.decorators.RepeatStream;
import com.rmsftc.cmd2.frp.decorators.RetryStream;
import com.rmsftc.cmd2.frp.forking.AwaitStream;
import com.rmsftc.cmd2.frp.forking.ScheduleStream;
import com.rmsftc.cmd2.frp.group.ParallelDeadlineStreamGroup;
import com.rmsftc.cmd2.frp.group.ParallelRaceStreamGroup;
import com.rmsftc.cmd2.frp.group.ParallelStreamGroup;
import com.rmsftc.cmd2.frp.group.SequentialStreamGroup;
import com.rmsftc.cmd2.frp.selectors.ConditionalStream;
import com.rmsftc.cmd2.frp.selectors.DeferredStream;
import com.rmsftc.cmd2.requirements.Token;
import com.rmsftc.cmd2.scheduler.ComposedStreams;
import com.rmsftc.cmd2.scheduler.Scheduler;
import com.rmsftc.cmd2.scheduler.StreamScheduler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static com.rmsftc.cmd2.TestCommands.recording;
import static com.rmsftc.cmd2.TestCommands.token;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GroupsDecoratorsTest {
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

    private void sharedTicks(int n) {
        for (int i = 0; i < n; i++) Scheduler.getInstance().execute();
    }

    // ---- groups ----

    @Test
    void sequentialRunsInOrder() {
        List<String> order = new ArrayList<>();
        Recording a = recording("a").finishesAfter(2);
        Recording b = recording("b").finishesAfter(1);
        SequentialStreamGroup group = new SequentialStreamGroup(a, b);
        scheduler.schedule(group);
        ticks(1);
        assertEquals(1, a.loopCount);
        assertEquals(0, b.initializeCount);
        ticks(1);
        assertEquals(Collections.singletonList(EndCondition.NATURALLY), a.ends);
        assertEquals(1, b.initializeCount);
        ticks(1);
        assertEquals(CommandLifecycle.FINISHED, scheduler.getLifecycle(group));
        assertEquals(1, b.loopCount);
        assertTrue(order.isEmpty());
    }

    @Test
    void emptyGroupsFinish() {
        Stream<Boolean> sequential = new SequentialStreamGroup();
        Stream<Boolean> parallel = new ParallelStreamGroup();
        Stream<Boolean> race = new ParallelRaceStreamGroup();
        scheduler.schedule(sequential);
        scheduler.schedule(parallel);
        scheduler.schedule(race);
        ticks(1);
        assertEquals(CommandLifecycle.FINISHED, scheduler.getLifecycle(sequential));
        assertEquals(CommandLifecycle.FINISHED, scheduler.getLifecycle(parallel));
        assertEquals(CommandLifecycle.FINISHED, scheduler.getLifecycle(race));
    }

    @Test
    void parallelFinishesWhenAllFinish() {
        Recording a = recording("a").finishesAfter(1);
        Recording b = recording("b").finishesAfter(3);
        ParallelStreamGroup group = new ParallelStreamGroup(a, b);
        scheduler.schedule(group);
        ticks(2);
        assertEquals(CommandLifecycle.RUNNING, scheduler.getLifecycle(group));
        ticks(1);
        assertEquals(CommandLifecycle.FINISHED, scheduler.getLifecycle(group));
    }

    @Test
    void raceInterruptsRest() {
        Recording fast = recording("fast").finishesAfter(1);
        Recording slow = recording("slow");
        ParallelRaceStreamGroup race = new ParallelRaceStreamGroup(fast, slow);
        scheduler.schedule(race);
        ticks(1);
        assertEquals(CommandLifecycle.FINISHED, scheduler.getLifecycle(race));
        assertEquals(Collections.singletonList(EndCondition.NATURALLY), fast.ends);
        assertEquals(Collections.singletonList(EndCondition.INTERRUPTED), slow.ends);
    }

    @Test
    void deadlineInterruptsRestOnlyWhenDeadlineFinishes() {
        Recording deadline = recording("deadline").finishesAfter(3);
        Recording other = recording("other").finishesAfter(1);
        Recording slow = recording("slow");
        ParallelDeadlineStreamGroup group =
                new ParallelDeadlineStreamGroup(deadline, other, slow);
        scheduler.schedule(group);
        ticks(2);
        assertEquals(CommandLifecycle.RUNNING, scheduler.getLifecycle(group));
        assertTrue(slow.ends.isEmpty());
        ticks(1);
        assertEquals(CommandLifecycle.FINISHED, scheduler.getLifecycle(group));
        assertEquals(Collections.singletonList(EndCondition.INTERRUPTED), slow.ends);
    }

    @Test
    void groupRequirementsAreSnapshotUnion() {
        Recording a = recording("a", arm);
        Recording b = recording("b", drive);
        ParallelStreamGroup group = new ParallelStreamGroup(a, b);
        assertTrue(group.getRequirements().contains(arm));
        assertTrue(group.getRequirements().contains(drive));
        assertEquals(2, group.getChildren().size());
        // Configure-before-compose: later child changes do not propagate.
        a.addRequirements(token("claw"));
        assertFalse(group.getRequirements().contains(token("claw")));
        assertThrows(UnsupportedOperationException.class,
                () -> group.getChildren().add(recording("x")));
    }

    @Test
    void composedChildCannotBeReused() {
        Recording child = recording("child", arm);
        new SequentialStreamGroup(child);
        assertTrue(ComposedStreams.isComposed(child));
        assertThrows(IllegalStateException.class,
                () -> new ParallelStreamGroup(child));
        assertThrows(IllegalStateException.class,
                () -> ComposedStreams.requireSchedulable(child));
        Recording fresh = recording("fresh");
        assertFalse(ComposedStreams.isComposed(fresh));
        ComposedStreams.requireSchedulable(fresh);
        ComposedStreams.markAllComposed("test", fresh);
        assertTrue(ComposedStreams.isComposed(fresh));
    }

    @Test
    void groupChildDonePolledOncePerTick() {
        Recording child = recording("child").finishesAfter(2);
        scheduler.schedule(new SequentialStreamGroup(child));
        ticks(2);
        assertEquals(2, child.loopCount);
        assertEquals(2, child.donePollCount);
    }

    @Test
    void sequentialGroupSuspendResume() {
        Recording a = recording("a", arm).finishesAfter(3);
        Recording b = recording("b").finishesAfter(1);
        Stream<Boolean> group = new SequentialStreamGroup(a, b);
        group.withInterruptionBehavior(InterruptionBehavior.SUSPEND_SELF);
        scheduler.schedule(group);
        ticks(1);
        Recording incoming = recording("incoming", arm).finishesAfter(1);
        scheduler.schedule(incoming);
        assertEquals(CommandLifecycle.SUSPENDED, scheduler.getLifecycle(group));
        assertEquals(Collections.singletonList(EndCondition.SUSPENDED), a.ends);
        assertEquals(0, b.initializeCount);

        ticks(1); // incoming finishes
        ticks(1); // group resumes: a resumes, not re-initializes
        assertEquals(1, a.initializeCount);
        assertEquals(1, a.resumeCount);
        assertEquals(2, a.loopCount);
        ticks(2);
        assertEquals(CommandLifecycle.FINISHED, scheduler.getLifecycle(group));
        assertEquals(1, b.loopCount);
    }

    @Test
    void parallelGroupSuspendResume() {
        Recording a = recording("a", arm).finishesAfter(2);
        Recording b = recording("b").finishesAfter(2);
        Stream<Boolean> group = new ParallelStreamGroup(a, b);
        group.withInterruptionBehavior(InterruptionBehavior.SUSPEND_SELF);
        scheduler.schedule(group);
        ticks(1);
        scheduler.schedule(recording("incoming", arm).finishesAfter(1));
        assertEquals(Collections.singletonList(EndCondition.SUSPENDED), a.ends);
        assertEquals(Collections.singletonList(EndCondition.SUSPENDED), b.ends);
        ticks(2);
        assertEquals(1, a.resumeCount);
        assertEquals(1, b.resumeCount);
        assertEquals(CommandLifecycle.FINISHED, scheduler.getLifecycle(group));
    }

    @Test
    void groupCancelWhileSuspendedDoesNotEndChildrenTwice() {
        Recording a = recording("a", arm);
        Stream<Boolean> group = new ParallelStreamGroup(a);
        group.withInterruptionBehavior(InterruptionBehavior.SUSPEND_SELF);
        scheduler.schedule(group);
        ticks(1);
        scheduler.schedule(recording("incoming", arm));
        assertEquals(CommandLifecycle.SUSPENDED, scheduler.getLifecycle(group));
        scheduler.cancel(group);
        assertEquals(Collections.singletonList(EndCondition.SUSPENDED), a.ends);
        assertEquals(CommandLifecycle.FINISHED, scheduler.getLifecycle(group));
    }

    @Test
    void streamsGroupFactories() {
        AtomicInteger count = new AtomicInteger();
        scheduler.schedule(Streams.sequence(
                Streams.runOnce(count::incrementAndGet),
                Streams.runOnce(count::incrementAndGet)));
        scheduler.schedule(Streams.parallel(
                Streams.runOnce(count::incrementAndGet)));
        scheduler.schedule(Streams.race(Streams.runOnce(count::incrementAndGet)));
        scheduler.schedule(Streams.deadline(
                Streams.runOnce(count::incrementAndGet),
                Streams.idle()));
        ticks(4);
        assertEquals(5, count.get());
    }

    // ---- CommandBase decorators ----

    @Test
    void andThenAlongWithRaceWithDeadline() {
        Recording a = recording("a").finishesAfter(1);
        Recording b = recording("b").finishesAfter(1);
        scheduler.schedule(a.andThen(b));
        ticks(2);
        assertEquals(1, b.loopCount);

        Recording c = recording("c").finishesAfter(1);
        Recording d = recording("d").finishesAfter(2);
        Stream<Boolean> parallel = c.alongWith(d);
        scheduler.schedule(parallel);
        ticks(2);
        assertEquals(CommandLifecycle.FINISHED, scheduler.getLifecycle(parallel));

        Recording e = recording("e").finishesAfter(1);
        Recording f = recording("f");
        scheduler.schedule(e.raceWith(f));
        ticks(1);
        assertEquals(Collections.singletonList(EndCondition.INTERRUPTED), f.ends);

        Recording g = recording("g").finishesAfter(1);
        Recording h = recording("h");
        scheduler.schedule(g.withDeadline(h));
        ticks(1);
        assertEquals(Collections.singletonList(EndCondition.INTERRUPTED), h.ends);

        Recording i = recording("i");
        Recording deadline = recording("deadline").finishesAfter(1);
        scheduler.schedule(i.deadlineWith(deadline));
        ticks(1);
        assertEquals(Collections.singletonList(EndCondition.INTERRUPTED), i.ends);
    }

    @Test
    void withTimeoutUntilOnlyWhile() {
        Recording slow = recording("slow");
        Stream<Boolean> timed = slow.withTimeout(0);
        scheduler.schedule(timed);
        ticks(1);
        assertEquals(CommandLifecycle.FINISHED, scheduler.getLifecycle(timed));
        assertEquals(Collections.singletonList(EndCondition.INTERRUPTED), slow.ends);

        Recording a = recording("a");
        Stream<Boolean> until = a.until(() -> true);
        scheduler.schedule(until);
        ticks(1);
        assertEquals(CommandLifecycle.FINISHED, scheduler.getLifecycle(until));

        Recording b = recording("b");
        boolean[] keepGoing = {true};
        Stream<Boolean> onlyWhile = b.onlyWhile(() -> keepGoing[0]);
        scheduler.schedule(onlyWhile);
        ticks(2);
        assertEquals(CommandLifecycle.RUNNING, scheduler.getLifecycle(onlyWhile));
        keepGoing[0] = false;
        ticks(1);
        assertEquals(CommandLifecycle.FINISHED, scheduler.getLifecycle(onlyWhile));
    }

    @Test
    void repeatedlyRestartsAndResumes() {
        Recording child = recording("child", arm).finishesAfter(1);
        Stream<Boolean> repeated = child.repeatedly();
        assertTrue(repeated.getRequirements().contains(arm));
        scheduler.schedule(repeated);
        ticks(3);
        assertEquals(3, child.loopCount);
        assertTrue(child.initializeCount >= 3);
        scheduler.cancel(repeated);
        assertEquals(EndCondition.INTERRUPTED, child.ends.get(child.ends.size() - 1));
    }

    @Test
    void finallyDoFiresOnceOnFinalEnd() {
        List<EndCondition> fired = new ArrayList<>();
        Recording child = recording("child").finishesAfter(1);
        scheduler.schedule(child.finallyDo(fired::add));
        ticks(1);
        assertEquals(Collections.singletonList(EndCondition.NATURALLY), fired);

        Recording interrupted = recording("interrupted");
        Stream<Boolean> wrapped = interrupted.finallyDo(fired::add);
        scheduler.schedule(wrapped);
        ticks(1);
        scheduler.cancel(wrapped);
        assertEquals(Arrays.asList(EndCondition.NATURALLY, EndCondition.INTERRUPTED),
                fired);
    }

    @Test
    void finallyDoDoesNotFireOnSuspendOrCancelWhileSuspended() {
        List<EndCondition> fired = new ArrayList<>();
        Recording child = recording("child", arm);
        Stream<Boolean> wrapped = child.finallyDo(fired::add);
        wrapped.withInterruptionBehavior(InterruptionBehavior.SUSPEND_SELF);
        scheduler.schedule(wrapped);
        ticks(1);
        scheduler.schedule(recording("incoming", arm));
        assertEquals(CommandLifecycle.SUSPENDED, scheduler.getLifecycle(wrapped));
        assertTrue(fired.isEmpty());
        scheduler.cancel(wrapped);
        // Scheduler does not end a suspended command again, so finallyDo
        // has not fired; the child was ended once with SUSPENDED.
        assertEquals(Collections.singletonList(EndCondition.SUSPENDED), child.ends);
    }

    @Test
    void beforeStartingOnlyIfUnless() {
        AtomicInteger count = new AtomicInteger();
        Recording a = recording("a").finishesAfter(1);
        scheduler.schedule(a.beforeStarting(count::incrementAndGet));
        ticks(3);
        assertEquals(1, count.get());
        assertEquals(1, a.loopCount);

        Recording b = recording("b").finishesAfter(1);
        scheduler.schedule(b.onlyIf(() -> false));
        ticks(3);
        assertEquals(0, b.loopCount);

        Recording c = recording("c").finishesAfter(1);
        scheduler.schedule(c.unless(() -> false));
        ticks(3);
        assertEquals(1, c.loopCount);
    }

    // ---- decorators ----

    @Test
    void callbackFiresOnceAndResumesChild() {
        List<EndCondition> fired = new ArrayList<>();
        Recording child = recording("child", arm).finishesAfter(2);
        CallbackStream callback = new CallbackStream(child, fired::add);
        assertTrue(callback.getRequirements().contains(arm));
        callback.withInterruptionBehavior(InterruptionBehavior.SUSPEND_SELF);
        scheduler.schedule(callback);
        ticks(1);
        scheduler.schedule(recording("incoming", arm).finishesAfter(1));
        assertTrue(fired.isEmpty());
        ticks(2);
        assertEquals(1, child.resumeCount);
        assertEquals(CommandLifecycle.FINISHED, scheduler.getLifecycle(callback));
        assertEquals(Collections.singletonList(EndCondition.NATURALLY), fired);
    }

    @Test
    void callbackCancelWhileSuspendedFiresWithoutSecondChildEnd() {
        List<EndCondition> fired = new ArrayList<>();
        Recording child = recording("child");
        CallbackStream callback = new CallbackStream(child, fired::add);
        callback.initialize();
        callback.end(EndCondition.SUSPENDED);
        assertTrue(fired.isEmpty());
        callback.end(EndCondition.INTERRUPTED);
        assertEquals(Collections.singletonList(EndCondition.INTERRUPTED), fired);
        assertEquals(Collections.singletonList(EndCondition.SUSPENDED), child.ends);
    }

    @Test
    void perpetualRestartsChild() {
        Recording child = recording("child").finishesAfter(1);
        PerpetualStream perpetual = new PerpetualStream(child);
        assertFalse(perpetual.done());
        scheduler.schedule(perpetual);
        ticks(3);
        assertEquals(3, child.loopCount);
        assertEquals(CommandLifecycle.RUNNING, scheduler.getLifecycle(perpetual));
        scheduler.cancel(perpetual);
    }

    @Test
    void repeatExactFactoryCount() {
        AtomicInteger factoryCalls = new AtomicInteger();
        RepeatStream repeat = new RepeatStream(() -> {
            factoryCalls.incrementAndGet();
            return recording("cycle").finishesAfter(1);
        }, 3);
        scheduler.schedule(repeat);
        ticks(5);
        assertEquals(3, factoryCalls.get());
        assertEquals(CommandLifecycle.FINISHED, scheduler.getLifecycle(repeat));
        assertTrue(repeat.done());
    }

    @Test
    void repeatZeroBuildsNothing() {
        AtomicInteger factoryCalls = new AtomicInteger();
        RepeatStream repeat = new RepeatStream(() -> {
            factoryCalls.incrementAndGet();
            return recording("cycle");
        }, 0);
        scheduler.schedule(repeat);
        ticks(1);
        assertEquals(0, factoryCalls.get());
        assertEquals(CommandLifecycle.FINISHED, scheduler.getLifecycle(repeat));
    }

    @Test
    void repeatUntilCondition() {
        AtomicInteger cycles = new AtomicInteger();
        Stream<Boolean> repeat = Streams.repeatUntil(
                () -> recording("cycle").finishesAfter(1),
                () -> cycles.incrementAndGet() >= 2);
        scheduler.schedule(repeat);
        ticks(5);
        assertEquals(CommandLifecycle.FINISHED, scheduler.getLifecycle(repeat));
    }

    @Test
    void repeatSuspendResumeCurrentCycle() {
        List<Recording> made = new ArrayList<>();
        RepeatStream repeat = new RepeatStream(() -> {
            Recording cycle = recording("cycle", arm).finishesAfter(2);
            made.add(cycle);
            return cycle;
        }, 1);
        repeat.requiring(arm);
        repeat.withInterruptionBehavior(InterruptionBehavior.SUSPEND_SELF);
        scheduler.schedule(repeat);
        ticks(1);
        scheduler.schedule(recording("incoming", arm).finishesAfter(1));
        ticks(2);
        assertEquals(1, made.size());
        assertEquals(1, made.get(0).resumeCount);
        assertEquals(CommandLifecycle.FINISHED, scheduler.getLifecycle(repeat));
    }

    @Test
    void retrySucceedsAndExhausts() {
        AtomicInteger attempts = new AtomicInteger();
        RetryStream retry = new RetryStream(() -> {
            attempts.incrementAndGet();
            return recording("attempt").finishesAfter(1);
        }, () -> attempts.get() >= 2, 3);
        scheduler.schedule(retry);
        ticks(5);
        assertEquals(2, attempts.get());
        assertEquals(CommandLifecycle.FINISHED, scheduler.getLifecycle(retry));

        AtomicInteger failedAttempts = new AtomicInteger();
        RetryStream exhausting = new RetryStream(() -> {
            failedAttempts.incrementAndGet();
            return recording("attempt").finishesAfter(1);
        }, () -> false, 2);
        scheduler.schedule(exhausting);
        ticks(6);
        assertEquals(3, failedAttempts.get()); // 1 + maxRetries
        assertEquals(CommandLifecycle.FINISHED, scheduler.getLifecycle(exhausting));

        assertThrows(IllegalArgumentException.class,
                () -> new RetryStream(() -> recording("x"), () -> true, -1));
    }

    @Test
    void conditionalChoosesAtInitialize() {
        Recording onTrue = recording("true", arm).finishesAfter(1);
        Recording onFalse = recording("false", drive).finishesAfter(1);
        ConditionalStream conditional = new ConditionalStream(onTrue, onFalse, () -> false);
        assertTrue(conditional.getRequirements().contains(arm));
        assertTrue(conditional.getRequirements().contains(drive));
        scheduler.schedule(conditional);
        ticks(1);
        assertEquals(0, onTrue.loopCount);
        assertEquals(1, onFalse.loopCount);
        assertEquals(CommandLifecycle.FINISHED, scheduler.getLifecycle(conditional));

        Stream<Boolean> viaFactory = Streams.conditional(
                recording("t").finishesAfter(1), recording("f"), () -> true);
        scheduler.schedule(viaFactory);
        ticks(1);
        assertEquals(CommandLifecycle.FINISHED, scheduler.getLifecycle(viaFactory));
    }

    @Test
    void deferredBuildsAtInitialize() {
        AtomicInteger built = new AtomicInteger();
        DeferredStream deferred = new DeferredStream(() -> {
            built.incrementAndGet();
            return recording("inner").finishesAfter(1);
        });
        assertEquals(0, built.get());
        scheduler.schedule(deferred);
        ticks(1);
        assertEquals(1, built.get());
        assertEquals(CommandLifecycle.FINISHED, scheduler.getLifecycle(deferred));

        DeferredStream nullInner = new DeferredStream(() -> null);
        scheduler.schedule(nullInner);
        ticks(1);
        assertEquals(CommandLifecycle.FINISHED, scheduler.getLifecycle(nullInner));

        Stream<Boolean> viaFactory = Streams.deferred(
                () -> recording("inner").finishesAfter(1));
        scheduler.schedule(viaFactory);
        ticks(1);
        assertEquals(CommandLifecycle.FINISHED, scheduler.getLifecycle(viaFactory));
    }

    @Test
    void decoratorFactories() {
        AtomicInteger count = new AtomicInteger();
        scheduler.schedule(Streams.callback(
                recording("child").finishesAfter(1),
                condition -> count.incrementAndGet()));
        scheduler.schedule(Streams.repeat(
                () -> recording("cycle").finishesAfter(1), 2));
        scheduler.schedule(Streams.retry(
                () -> recording("attempt").finishesAfter(1), () -> true, 1));
        Stream<Boolean> perpetual = Streams.perpetual(
                recording("child").finishesAfter(1));
        scheduler.schedule(perpetual);
        ticks(4);
        assertEquals(1, count.get());
        scheduler.cancel(perpetual);
    }

    // ---- proxy / await / schedule (shared scheduler) ----

    @Test
    void proxyRunsInnerAndClaimsNoRequirements() {
        Recording inner = recording("inner", arm).finishesAfter(2);
        Stream<Boolean> proxy = inner.asProxy();
        assertTrue(proxy.getRequirements().isEmpty());
        assertFalse(ComposedStreams.isComposed(inner));
        proxy.schedule();
        sharedTicks(2); // proxy initializes + schedules inner, inner ticks
        assertEquals(1, inner.loopCount);
        sharedTicks(2);
        assertEquals(CommandLifecycle.FINISHED,
                Scheduler.getInstance().getLifecycle(proxy));
        assertEquals(CommandLifecycle.FINISHED,
                Scheduler.getInstance().getLifecycle(inner));
    }

    @Test
    void proxyInterruptCancelsInner() {
        Recording inner = recording("inner", arm);
        Stream<Boolean> proxy = Streams.proxy(inner);
        proxy.schedule();
        sharedTicks(1);
        proxy.cancel();
        assertEquals(Collections.singletonList(EndCondition.INTERRUPTED), inner.ends);
    }

    @Test
    void proxySuspendCancelsInnerAndResumeReschedules() {
        Recording inner = recording("inner", arm).finishesAfter(3);
        Stream<Boolean> proxy = Streams.proxy(inner);
        proxy.requiring(drive);
        proxy.withInterruptionBehavior(InterruptionBehavior.SUSPEND_SELF);
        proxy.schedule();
        sharedTicks(2);
        assertEquals(1, inner.loopCount);

        recording("incoming", drive).finishesAfter(1).schedule();
        assertEquals(CommandLifecycle.SUSPENDED,
                Scheduler.getInstance().getLifecycle(proxy));
        assertEquals(Collections.singletonList(EndCondition.INTERRUPTED), inner.ends);

        sharedTicks(3); // incoming finishes, proxy resumes, inner restarts
        assertEquals(2, inner.initializeCount);
        sharedTicks(3);
        assertEquals(CommandLifecycle.FINISHED,
                Scheduler.getInstance().getLifecycle(inner));
        assertEquals(CommandLifecycle.FINISHED,
                Scheduler.getInstance().getLifecycle(proxy));
    }

    @Test
    void proxyRejectedInnerFinishesImmediately() {
        Recording holder = recording("holder", arm);
        holder.withInterruptionBehavior(InterruptionBehavior.CANCEL_INCOMING);
        holder.schedule();
        Recording inner = recording("inner", arm);
        Stream<Boolean> proxy = Streams.proxy(inner);
        proxy.schedule();
        sharedTicks(1);
        assertEquals(CommandLifecycle.FINISHED,
                Scheduler.getInstance().getLifecycle(proxy));
        assertEquals(0, inner.loopCount);
    }

    @Test
    void awaitWaitsAndInterruptCancelsInner() {
        Recording inner = recording("inner", arm).finishesAfter(2);
        AwaitStream await = new AwaitStream(inner);
        assertTrue(await.getRequirements().isEmpty());
        await.schedule();
        sharedTicks(4);
        assertEquals(CommandLifecycle.FINISHED,
                Scheduler.getInstance().getLifecycle(await));

        Recording inner2 = recording("inner2", arm);
        Stream<Boolean> await2 = Streams.await(inner2);
        await2.schedule();
        sharedTicks(1);
        await2.cancel();
        assertEquals(Collections.singletonList(EndCondition.INTERRUPTED), inner2.ends);
    }

    @Test
    void awaitSuspendReschedulesInner() {
        Recording inner = recording("inner", arm).finishesAfter(2);
        Stream<Boolean> await = Streams.await(inner);
        await.requiring(drive);
        await.withInterruptionBehavior(InterruptionBehavior.SUSPEND_SELF);
        await.schedule();
        sharedTicks(2); // await schedules inner, inner ticks once
        assertEquals(1, inner.loopCount);
        recording("incoming", drive).finishesAfter(1).schedule();
        assertEquals(Collections.singletonList(EndCondition.INTERRUPTED), inner.ends);
        sharedTicks(3); // incoming finishes, await resumes, inner restarts
        assertEquals(2, inner.initializeCount);
        sharedTicks(3);
        assertEquals(CommandLifecycle.FINISHED,
                Scheduler.getInstance().getLifecycle(await));
    }

    @Test
    void scheduleStreamForksInner() {
        Recording inner = recording("inner", arm).finishesAfter(2);
        ScheduleStream fork = new ScheduleStream(inner);
        assertTrue(fork.done());
        fork.schedule();
        sharedTicks(1);
        assertEquals(CommandLifecycle.FINISHED,
                Scheduler.getInstance().getLifecycle(fork));
        assertEquals(CommandLifecycle.RUNNING,
                Scheduler.getInstance().getLifecycle(inner));
        sharedTicks(2);
        assertEquals(CommandLifecycle.FINISHED,
                Scheduler.getInstance().getLifecycle(inner));

        Recording inner2 = recording("inner2").finishesAfter(1);
        Streams.schedule(inner2).schedule();
        sharedTicks(2);
        assertEquals(CommandLifecycle.FINISHED,
                Scheduler.getInstance().getLifecycle(inner2));
    }

    @Test
    void rawChildDoneNotPolledByGroup() {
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
        scheduler.schedule(new SequentialStreamGroup(raw));
        ticks(1);
        assertEquals(0, donePolls.get());
    }
}
