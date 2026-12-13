package com.rmsftc.cmd2;

import com.rmsftc.cmd2.behavior.BlockedBehavior;
import com.rmsftc.cmd2.behavior.CommandLifecycle;
import com.rmsftc.cmd2.behavior.ConflictBehavior;
import com.rmsftc.cmd2.behavior.EndCondition;
import com.rmsftc.cmd2.behavior.InterruptionBehavior;
import com.rmsftc.cmd2.frp.FunctionalStream;
import com.rmsftc.cmd2.frp.Stream;
import com.rmsftc.cmd2.frp.StreamBuilder;
import com.rmsftc.cmd2.frp.Streams;
import com.rmsftc.cmd2.frp.WaitStream;
import com.rmsftc.cmd2.frp.WaitUntilStream;
import com.rmsftc.cmd2.requirements.Token;
import com.rmsftc.cmd2.scheduler.Scheduler;
import com.rmsftc.cmd2.scheduler.StreamScheduler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static com.rmsftc.cmd2.TestCommands.token;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StreamOperatorsTest {
    private StreamScheduler scheduler;

    @BeforeEach
    void setUp() {
        Scheduler.getInstance().reset();
        scheduler = new StreamScheduler();
    }

    private void ticks(int n) {
        for (int i = 0; i < n; i++) scheduler.execute();
    }

    @Test
    void sourceMemoizedPerTick() {
        AtomicInteger calls = new AtomicInteger();
        Stream<Integer> source = Streams.source(calls::incrementAndGet);
        assertEquals(1, source.get());
        assertEquals(1, source.get());
        Streams.tick();
        assertEquals(2, source.get());
        assertEquals(2, calls.get());
    }

    @Test
    void constantAndMap() {
        assertEquals("x", Streams.constant("x").get());
        AtomicInteger value = new AtomicInteger(3);
        Stream<Integer> doubled = Streams.source(value::get).map(v -> v * 2);
        assertEquals(6, doubled.get());
        value.set(4);
        Streams.tick();
        assertEquals(8, doubled.get());
    }

    @Test
    void filterHoldsLastPassing() {
        AtomicInteger value = new AtomicInteger(1);
        Stream<Integer> filtered = Streams.source(value::get).filter(v -> v % 2 == 0, 0);
        assertEquals(0, filtered.get());
        value.set(2);
        Streams.tick();
        assertEquals(2, filtered.get());
        value.set(3);
        Streams.tick();
        assertEquals(2, filtered.get());
    }

    @Test
    void flatMapFollowsNewestInner() {
        AtomicInteger value = new AtomicInteger(1);
        Stream<Integer> flat = Streams.source(value::get)
                .flatMap(v -> Streams.constant(v * 10));
        assertEquals(10, flat.get());
        value.set(2);
        Streams.tick();
        assertEquals(20, flat.get());
    }

    @Test
    void distinctUntilChangedAndPeek() {
        AtomicInteger value = new AtomicInteger(1);
        List<Integer> peeked = new ArrayList<>();
        Stream<Integer> stream = Streams.source(value::get)
                .distinctUntilChanged().peek(peeked::add);
        assertEquals(1, stream.get());
        Streams.tick();
        assertEquals(1, stream.get());
        value.set(2);
        Streams.tick();
        assertEquals(2, stream.get());
        assertEquals(Arrays.asList(1, 2), peeked);
    }

    @Test
    void scanAccumulatesOncePerTick() {
        Stream<Integer> sum = Streams.constant(2).scan(0, Integer::sum);
        assertEquals(2, sum.get());
        assertEquals(2, sum.get());
        Streams.tick();
        assertEquals(4, sum.get());
    }

    @Test
    void startWithAndSkip() {
        AtomicInteger value = new AtomicInteger(9);
        Stream<Integer> started = Streams.source(value::get).startWith(-1);
        assertEquals(-1, started.get());
        Streams.tick();
        assertEquals(9, started.get());

        Stream<Integer> skipped = Streams.source(value::get).skip(2, -1);
        assertEquals(-1, skipped.get());
        Streams.tick();
        assertEquals(-1, skipped.get());
        Streams.tick();
        assertEquals(9, skipped.get());
    }

    @Test
    void debounceThrottleDelayWithZeroMillis() {
        AtomicInteger value = new AtomicInteger(1);
        Stream<Integer> debounced = Streams.source(value::get).debounce(0);
        assertEquals(1, debounced.get());
        value.set(2);
        Streams.tick();
        assertEquals(2, debounced.get());

        Stream<Integer> throttled = Streams.source(value::get).throttle(0);
        assertEquals(2, throttled.get());
        value.set(3);
        Streams.tick();
        assertEquals(3, throttled.get());

        Stream<Integer> delayed = Streams.source(value::get).delay(0);
        assertEquals(3, delayed.get());
    }

    @Test
    void debounceHoldsUntilMillisPass() {
        AtomicInteger value = new AtomicInteger(1);
        Stream<Integer> debounced = Streams.source(value::get).debounce(60_000);
        assertEquals(1, debounced.get());
        value.set(2);
        Streams.tick();
        assertEquals(1, debounced.get());
    }

    @Test
    void terminalStyleQueries() {
        AtomicInteger value = new AtomicInteger(5);
        Stream<Integer> source = Streams.source(value::get);
        Stream<Long> count = source.count();
        Stream<Boolean> any = source.anyMatch(v -> v > 10);
        Stream<Boolean> all = source.allMatch(v -> v > 0);
        Stream<Boolean> none = source.noneMatch(v -> v > 10);
        Stream<Optional<Integer>> first = source.findFirst(v -> v > 10);
        Stream<Optional<Integer>> min = source.min(Integer::compareTo);
        Stream<Optional<Integer>> max = source.max(Integer::compareTo);
        Stream<List<Integer>> collected = source.collect();
        assertEquals(1L, count.get());
        assertFalse(any.get());
        assertTrue(all.get());
        assertTrue(none.get());
        assertFalse(first.get().isPresent());
        assertEquals(Optional.of(5), min.get());
        assertEquals(Optional.of(5), max.get());
        assertEquals(Collections.singletonList(5), collected.get());

        value.set(20);
        Streams.tick();
        assertEquals(2L, count.get());
        assertTrue(any.get());
        assertFalse(none.get());
        assertEquals(Optional.of(20), first.get());
        assertEquals(Optional.of(5), min.get());
        assertEquals(Optional.of(20), max.get());
        assertEquals(Arrays.asList(5, 20), collected.get());
    }

    @Test
    void subscribeNotifiesOnChangeOnly() {
        AtomicInteger value = new AtomicInteger(1);
        List<Integer> seen = new ArrayList<>();
        Stream<Integer> stream = Streams.source(value::get).subscribe(seen::add);
        scheduler.schedule(stream);
        ticks(2);
        assertEquals(Collections.singletonList(1), seen);
        value.set(2);
        ticks(2);
        assertEquals(Arrays.asList(1, 2), seen);
    }

    @Test
    void subscribeCommandAndFactory() {
        AtomicInteger value = new AtomicInteger(0);
        AtomicInteger fired = new AtomicInteger();
        Stream<Integer> stream = Streams.source(value::get)
                .subscribe(() -> Streams.runOnce(fired::incrementAndGet));
        stream.schedule();
        Scheduler.getInstance().execute();
        value.set(1);
        Scheduler.getInstance().execute();
        Scheduler.getInstance().execute();
        assertEquals(2, fired.get());
    }

    @Test
    void untilReturnsDerivedAndDoesNotMutateSource() {
        AtomicInteger value = new AtomicInteger(0);
        Token arm = token("arm");
        Stream<Integer> source = Streams.source(value::get).requiring(arm);
        Stream<Integer> derived = source.until(v -> v >= 2);
        assertTrue(derived != source);
        assertTrue(derived.getRequirements().contains(arm));

        scheduler.schedule(derived);
        ticks(1);
        assertFalse(derived.done());
        value.set(2);
        ticks(1);
        assertEquals(CommandLifecycle.FINISHED, scheduler.getLifecycle(derived));
        // Source itself never gained a completion condition.
        assertFalse(source.done());
        assertEquals(CommandLifecycle.UNKNOWN, scheduler.getLifecycle(source));
    }

    @Test
    void untilPredicateEvaluatedOncePerTick() {
        AtomicInteger predicateCalls = new AtomicInteger();
        Stream<Integer> derived = Streams.constant(1).until(v -> {
            predicateCalls.incrementAndGet();
            return false;
        });
        scheduler.schedule(derived);
        ticks(1);
        int afterTick = predicateCalls.get();
        assertEquals(1, afterTick);
        derived.done();
        derived.done();
        derived.get();
        assertEquals(afterTick, predicateCalls.get());
    }

    @Test
    void chainedUntilFinishesOnEither() {
        AtomicInteger value = new AtomicInteger(0);
        Stream<Integer> derived = Streams.source(value::get)
                .until(v -> v == 1)
                .until(v -> v == 2);
        scheduler.schedule(derived);
        ticks(1);
        value.set(1);
        ticks(1);
        assertEquals(CommandLifecycle.FINISHED, scheduler.getLifecycle(derived));
    }

    @Test
    void completionCarriesThroughMap() {
        AtomicInteger value = new AtomicInteger(0);
        Stream<String> mapped = Streams.source(value::get)
                .until(v -> v >= 1)
                .map(v -> "v" + v);
        scheduler.schedule(mapped);
        ticks(1);
        value.set(1);
        ticks(1);
        assertEquals(CommandLifecycle.FINISHED, scheduler.getLifecycle(mapped));
    }

    @Test
    void takeCountsTicksInComputeNotPredicate() {
        Stream<Integer> taken = Streams.constant(7).take(2);
        scheduler.schedule(taken);
        ticks(1);
        assertEquals(CommandLifecycle.RUNNING, scheduler.getLifecycle(taken));
        // Extra done()/get() polls in the same tick must not advance it.
        taken.done();
        taken.get();
        taken.done();
        assertEquals(CommandLifecycle.RUNNING, scheduler.getLifecycle(taken));
        ticks(1);
        assertEquals(CommandLifecycle.FINISHED, scheduler.getLifecycle(taken));
    }

    @Test
    void takeZeroFinishesFirstTickAndSourceReusable() {
        Stream<Integer> source = Streams.constant(1);
        Stream<Integer> zero = source.take(0);
        Stream<Integer> three = source.take(3);
        scheduler.schedule(zero);
        scheduler.schedule(three);
        ticks(1);
        assertEquals(CommandLifecycle.FINISHED, scheduler.getLifecycle(zero));
        assertEquals(CommandLifecycle.RUNNING, scheduler.getLifecycle(three));
        ticks(2);
        assertEquals(CommandLifecycle.FINISHED, scheduler.getLifecycle(three));
        assertFalse(source.done());
    }

    @Test
    void derivedSnapshotsRequirementsAndMetadata() {
        Token arm = token("arm");
        Token drive = token("drive");
        Stream<Integer> source = Streams.constant(1).requiring(arm);
        source.withPriority(5);
        source.withInterruptionBehavior(InterruptionBehavior.SUSPEND_SELF);
        source.withConflictBehavior(ConflictBehavior.QUEUE);
        source.withBlockedBehavior(BlockedBehavior.QUEUE);
        Stream<Integer> derived = source.map(v -> v + 1);
        assertTrue(derived.getRequirements().contains(arm));
        assertEquals(5, derived.priority().getValue());
        assertEquals(InterruptionBehavior.SUSPEND_SELF, derived.getInterruptionBehavior());
        assertEquals(ConflictBehavior.QUEUE, derived.getConflictBehavior());
        assertEquals(BlockedBehavior.QUEUE, derived.getBlockedBehavior());

        // Configure-before-compose: later source changes do not propagate.
        source.requiring(drive);
        source.withPriority(9);
        assertFalse(derived.getRequirements().contains(drive));
        assertEquals(5, derived.priority().getValue());
    }

    @Test
    void combineLatestPropagatesRequirements() {
        Token arm = token("arm");
        Token drive = token("drive");
        Stream<Integer> a = Streams.constant(2).requiring(arm);
        Stream<Integer> b = Streams.constant(3).requiring(drive);
        Stream<Integer> combined = Streams.combineLatest(a, b, Integer::sum);
        assertEquals(5, combined.get());
        assertTrue(combined.getRequirements().contains(arm));
        assertTrue(combined.getRequirements().contains(drive));
    }

    @Test
    void concatPropagatesRequirementsAndSwitches() {
        Token arm = token("arm");
        Token drive = token("drive");
        Token claw = token("claw");
        boolean[] switched = {false};
        Stream<Integer> concat = Streams.concat(
                Streams.constant(1).requiring(arm),
                Streams.source(() -> switched[0]).requiring(drive),
                Streams.constant(2).requiring(claw));
        assertEquals(1, concat.get());
        assertTrue(concat.getRequirements().contains(arm));
        assertTrue(concat.getRequirements().contains(drive));
        assertTrue(concat.getRequirements().contains(claw));
        switched[0] = true;
        Streams.tick();
        assertEquals(2, concat.get());
    }

    @Test
    void streamBuilderBuildsConfiguredStream() {
        Token arm = token("arm");
        AtomicInteger value = new AtomicInteger(0);
        List<Integer> seen = new ArrayList<>();
        Stream<Integer> stream = new StreamBuilder<Integer>()
                .named("speed")
                .source(value::get)
                .requiring(arm)
                .until(v -> v >= 10)
                .onValue(seen::add)
                .priority(3)
                .interruptionBehavior(InterruptionBehavior.SUSPEND_SELF)
                .conflictBehavior(ConflictBehavior.QUEUE)
                .blockedBehavior(BlockedBehavior.QUEUE)
                .build();
        assertEquals("speed", stream.getName());
        assertTrue(stream.getRequirements().contains(arm));
        assertEquals(3, stream.priority().getValue());
        assertEquals(InterruptionBehavior.SUSPEND_SELF, stream.getInterruptionBehavior());
        scheduler.schedule(stream);
        ticks(1);
        value.set(10);
        ticks(1);
        assertEquals(CommandLifecycle.FINISHED, scheduler.getLifecycle(stream));
        assertEquals(Arrays.asList(0, 10), seen);
    }

    @Test
    void streamBuilderNeedsSource() {
        assertThrows(IllegalStateException.class, () -> new StreamBuilder<>().build());
    }

    @Test
    void functionalStreamLifecycleAndResume() {
        AtomicInteger starts = new AtomicInteger();
        AtomicInteger loops = new AtomicInteger();
        AtomicInteger resumes = new AtomicInteger();
        List<EndCondition> ends = new ArrayList<>();
        Token arm = token("arm");
        FunctionalStream stream = new FunctionalStream("fn",
                starts::incrementAndGet, loops::incrementAndGet,
                () -> loops.get() >= 2, ends::add, resumes::incrementAndGet, arm);
        assertTrue(stream.getRequirements().contains(arm));
        scheduler.schedule(stream);
        ticks(1);
        stream.end(EndCondition.SUSPENDED);
        assertEquals(Collections.singletonList(EndCondition.SUSPENDED), ends);
        stream.resume();
        assertEquals(1, resumes.get());
        ticks(1);
        assertEquals(CommandLifecycle.FINISHED, scheduler.getLifecycle(stream));
        assertEquals(1, starts.get());
        assertEquals(2, loops.get());

        // Cancelling while suspended does not end a second time.
        List<EndCondition> guardEnds = new ArrayList<>();
        FunctionalStream guard = new FunctionalStream("guard", () -> {
        }, () -> {
        }, () -> false, guardEnds::add);
        guard.initialize();
        guard.end(EndCondition.SUSPENDED);
        guard.end(EndCondition.INTERRUPTED);
        assertEquals(Collections.singletonList(EndCondition.SUSPENDED), guardEnds);
    }

    @Test
    void lifecycleStreamResumeHook() {
        AtomicInteger resumes = new AtomicInteger();
        AtomicInteger loops = new AtomicInteger();
        Stream<Boolean> stream = Stream.lifecycle("lc", () -> {
        }, loops::incrementAndGet, () -> loops.get() >= 2, condition -> {
        }, resumes::incrementAndGet);
        scheduler.schedule(stream);
        ticks(1);
        stream.resume();
        assertEquals(1, resumes.get());
        ticks(1);
        assertEquals(CommandLifecycle.FINISHED, scheduler.getLifecycle(stream));
    }

    @Test
    void waitStreamZeroAndLong() {
        Stream<Boolean> zero = new WaitStream(0);
        scheduler.schedule(zero);
        ticks(1);
        assertEquals(CommandLifecycle.FINISHED, scheduler.getLifecycle(zero));

        Stream<Boolean> longWait = Streams.waitMs(60_000);
        scheduler.schedule(longWait);
        ticks(2);
        assertEquals(CommandLifecycle.RUNNING, scheduler.getLifecycle(longWait));
        assertFalse(longWait.done());
    }

    @Test
    void waitStreamSuspendPausesTimer() {
        WaitStream wait = new WaitStream(60_000);
        wait.initialize();
        wait.end(EndCondition.SUSPENDED);
        wait.resume();
        Streams.tick();
        assertFalse(wait.done());
    }

    @Test
    void waitUntilStream() {
        boolean[] ready = {false};
        Stream<Boolean> wait = new WaitUntilStream(() -> ready[0]);
        scheduler.schedule(wait);
        ticks(1);
        assertEquals(CommandLifecycle.RUNNING, scheduler.getLifecycle(wait));
        ready[0] = true;
        ticks(1);
        assertEquals(CommandLifecycle.FINISHED, scheduler.getLifecycle(wait));
        assertEquals("WaitUntil", Streams.waitUntil(() -> true).getName());
    }

    @Test
    void streamsFactories() throws Exception {
        AtomicInteger count = new AtomicInteger();
        Token arm = token("arm");

        Stream<Boolean> runOnce = Streams.runOnce(count::incrementAndGet, arm);
        assertTrue(runOnce.getRequirements().contains(arm));
        scheduler.schedule(runOnce);
        ticks(1);
        assertEquals(1, count.get());
        assertEquals(CommandLifecycle.FINISHED, scheduler.getLifecycle(runOnce));

        Stream<Boolean> run = Streams.run(count::incrementAndGet, arm);
        scheduler.schedule(run);
        ticks(2);
        assertEquals(3, count.get());
        scheduler.cancel(run);

        AtomicInteger started = new AtomicInteger();
        AtomicInteger ended = new AtomicInteger();
        Stream<Boolean> startEnd = Streams.startEnd(
                started::incrementAndGet, ended::incrementAndGet);
        scheduler.schedule(startEnd);
        ticks(2);
        assertEquals(1, started.get());
        scheduler.cancel(startEnd);
        assertEquals(1, ended.get());

        Stream<Boolean> runEnd = Streams.runEnd(
                count::incrementAndGet, ended::incrementAndGet);
        scheduler.schedule(runEnd);
        ticks(1);
        scheduler.cancel(runEnd);
        assertEquals(2, ended.get());

        Stream<Boolean> none = Streams.none();
        scheduler.schedule(none);
        ticks(1);
        assertEquals(CommandLifecycle.FINISHED, scheduler.getLifecycle(none));

        Stream<Boolean> idle = Streams.idle(arm);
        assertTrue(idle.getRequirements().contains(arm));
        scheduler.schedule(idle);
        ticks(2);
        assertEquals(CommandLifecycle.RUNNING, scheduler.getLifecycle(idle));
        scheduler.cancel(idle);

        Stream<Boolean> print = Streams.print("hello cmd2 test");
        scheduler.schedule(print);
        ticks(1);
        assertEquals(CommandLifecycle.FINISHED, scheduler.getLifecycle(print));

        CountDownLatch latch = new CountDownLatch(1);
        Stream<Boolean> notifier = Streams.notifier(0, latch::countDown);
        scheduler.schedule(notifier);
        ticks(1);
        assertTrue(latch.await(2, TimeUnit.SECONDS));
    }

    @Test
    void eitherSelectDeferFactories() {
        AtomicInteger count = new AtomicInteger();
        Stream<Boolean> either = Streams.either(
                Streams.runOnce(count::incrementAndGet),
                Streams.runOnce(() -> count.addAndGet(10)),
                () -> false);
        scheduler.schedule(either);
        ticks(3);
        assertEquals(10, count.get());

        java.util.Map<String, com.rmsftc.cmd2.command.Command> options =
                new java.util.HashMap<>();
        options.put("a", Streams.runOnce(count::incrementAndGet));
        Stream<Boolean> select = Streams.select(() -> "missing", options);
        scheduler.schedule(select);
        ticks(1);
        assertEquals(CommandLifecycle.FINISHED, scheduler.getLifecycle(select));
        assertEquals(10, count.get());

        AtomicInteger built = new AtomicInteger();
        Stream<Boolean> defer = Streams.defer(() -> {
            built.incrementAndGet();
            return Streams.runOnce(count::incrementAndGet);
        });
        assertEquals(0, built.get());
        scheduler.schedule(defer);
        ticks(3);
        assertEquals(1, built.get());
        assertEquals(11, count.get());

        Stream<Boolean> deferNull = Streams.defer(() -> null);
        scheduler.schedule(deferNull);
        ticks(1);
        assertEquals(CommandLifecycle.FINISHED, scheduler.getLifecycle(deferNull));
    }

    @Test
    void deferDoesNotPollInnerDone() {
        AtomicInteger donePolls = new AtomicInteger();
        com.rmsftc.cmd2.command.Command inner = new com.rmsftc.cmd2.command.Command() {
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
        Stream<Boolean> defer = Streams.defer(() -> inner);
        scheduler.schedule(defer);
        ticks(1);
        assertEquals(CommandLifecycle.FINISHED, scheduler.getLifecycle(defer));
        assertEquals(0, donePolls.get());
    }

    @Test
    void tickIdAdvancesWithScheduler() {
        long before = Streams.tickId();
        ticks(2);
        assertEquals(before + 2, Streams.tickId());
    }
}
