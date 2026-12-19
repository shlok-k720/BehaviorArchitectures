package com.rmsftc.cmd2;

import com.rmsftc.cmd2.behavior.BlockedBehavior;
import com.rmsftc.cmd2.behavior.ConflictBehavior;
import com.rmsftc.cmd2.behavior.InterruptionBehavior;
import com.rmsftc.cmd2.behavior.ScheduleResult;
import com.rmsftc.cmd2.dsl.TextScript;
import com.rmsftc.cmd2.dsl.VerbRegistry;
import com.rmsftc.cmd2.frp.Streams;
import com.rmsftc.utils.logger.LogLevel;
import com.rmsftc.utils.logger.Logger;
import com.rmsftc.cmd2.logging.LogType;
import com.rmsftc.cmd2.requirements.Token;
import com.rmsftc.cmd2.scheduler.StreamScheduler;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import java.util.ArrayList;
import java.util.List;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Typed logging: scheduler lifecycle and every rejection reason are
 * visible, DSL events carry the DSL type, and the quiet filter drops
 * INFO but never WARN/ERROR.
 */
class LoggingTest {

    private static final class Event {
        final com.rmsftc.utils.logger.LogType type;
        final LogLevel level;
        final String caption;
        final String message;

        Event(com.rmsftc.utils.logger.LogType type, LogLevel level, String caption, String message) {
            this.type = type;
            this.level = level;
            this.caption = caption;
            this.message = message;
        }
    }

    private final List<Event> events = new ArrayList<>();

    @BeforeEach
    void capture() {
        Logger.reset();
        Logger.setEnabledTypes(LogType.CMD2, LogType.DSL);
        Logger.attachSink((type, level, caption, message) ->
                events.add(new Event(type, level, caption, message)));
    }

    @AfterEach
    void restore() {
        Logger.reset();
                    }

    private boolean anyMessage(String fragment) {
        return events.stream().anyMatch(e -> e.message.contains(fragment));
    }

    @Test
    void scheduledQueuedSuspendedResumedAndEndedAreLogged() {
        StreamScheduler scheduler = new StreamScheduler();
        Token arm = TestCommands.token("arm");
        TestCommands.Recording holder =
                TestCommands.recording("holder", arm);
        holder.withInterruptionBehavior(InterruptionBehavior.SUSPEND_SELF);
        assertEquals(ScheduleResult.SCHEDULED, scheduler.schedule(holder));
        scheduler.execute();

        TestCommands.Recording interrupter =
                TestCommands.recording("interrupter", arm).finishesAfter(1);
        assertEquals(ScheduleResult.SCHEDULED,
                scheduler.schedule(interrupter));
        scheduler.execute(); // interrupter finishes, holder resumes next tick
        scheduler.execute();

        assertTrue(anyMessage("holder scheduled"));
        assertTrue(anyMessage("holder suspended by interrupter"));
        assertTrue(anyMessage("interrupter ended NATURALLY"));
        assertTrue(anyMessage("holder resumed"));
        assertTrue(events.stream().allMatch(e -> e.type == LogType.CMD2));
    }

    @Test
    void everyRejectionReasonIsLoggedAtWarn() {
        StreamScheduler scheduler = new StreamScheduler();
        Token arm = TestCommands.token("arm");

        TestCommands.Recording immovable =
                TestCommands.recording("immovable", arm);
        immovable.withInterruptionBehavior(
                InterruptionBehavior.CANCEL_INCOMING);
        scheduler.schedule(immovable);
        assertEquals(ScheduleResult.REJECTED, scheduler.schedule(
                TestCommands.recording("hopeful", arm)));
        assertEquals(ScheduleResult.ALREADY_RUNNING,
                scheduler.schedule(immovable));
        scheduler.cancel(immovable);

        TestCommands.Recording boss = TestCommands.recording("boss", arm);
        boss.withPriority(10);
        scheduler.schedule(boss);
        assertEquals(ScheduleResult.REJECTED, scheduler.schedule(
                TestCommands.recording("junior", arm)));
        scheduler.cancel(boss);

        scheduler.schedule(TestCommands.recording("holder", arm));
        TestCommands.Recording polite =
                TestCommands.recording("polite", arm);
        polite.withConflictBehavior(ConflictBehavior.CANCEL);
        assertEquals(ScheduleResult.REJECTED, scheduler.schedule(polite));

        List<Event> warnings = new ArrayList<>();
        for (Event event : events) {
            if (event.level == LogLevel.WARN) warnings.add(event);
        }
        assertEquals(4, warnings.size());
        assertTrue(anyMessage("hopeful rejected: immovable"
                + " cannot be interrupted"));
        assertTrue(anyMessage("immovable rejected: already running"));
        assertTrue(anyMessage("junior rejected: blocked by"
                + " higher-priority boss"));
        assertTrue(anyMessage("polite rejected: conflict with holder"));
    }

    @Test
    void queuedPromotionIsLogged() {
        StreamScheduler scheduler = new StreamScheduler();
        Token arm = TestCommands.token("arm");
        TestCommands.Recording boss = TestCommands.recording("boss", arm);
        boss.withPriority(10);
        scheduler.schedule(boss);

        TestCommands.Recording waiter = TestCommands.recording("waiter", arm);
        waiter.withBlockedBehavior(BlockedBehavior.QUEUE);
        assertEquals(ScheduleResult.QUEUED, scheduler.schedule(waiter));
        scheduler.cancel(boss);
        scheduler.execute();

        assertTrue(anyMessage("waiter queued"));
        assertTrue(anyMessage("waiter promoted from queue"));
    }

    @Test
    void aThrowingCommandLogsAnErrorAndStillPropagates() {
        StreamScheduler scheduler = new StreamScheduler();
        scheduler.schedule(Streams.run(() -> {
            throw new IllegalStateException("stream boom");
        }).withName("boom"));
        assertThrows(IllegalStateException.class, scheduler::execute);
        assertTrue(events.stream().anyMatch(e ->
                e.level == LogLevel.ERROR
                        && e.message.contains("boom threw")));
    }

    @Test
    void quietFilterDropsInfoButWarnAndErrorAlwaysPass() {
        Logger.setEnabledTypes(); // quiet
        StreamScheduler scheduler = new StreamScheduler();
        Token arm = TestCommands.token("arm");
        TestCommands.Recording boss = TestCommands.recording("boss", arm);
        boss.withPriority(10);
        scheduler.schedule(boss); // INFO scheduled: dropped
        scheduler.schedule(TestCommands.recording("junior", arm)); // WARN
        Logger.error(LogType.CMD2, "cmd2", "manual error");

        assertTrue(events.stream().noneMatch(e -> e.level == LogLevel.INFO));
        assertEquals(2, events.size());
        assertEquals(LogLevel.WARN, events.get(0).level);
        assertEquals(LogLevel.ERROR, events.get(1).level);
    }

    @Test
    void dslEventsCarryTheDslType() {
        VerbRegistry verbs = new VerbRegistry()
                .registerNoArgs("shoot", () -> Streams.runOnce(() -> {
                }));
        TextScript.parse(verbs, "shoot\nwait 100");
        assertTrue(events.stream().anyMatch(e ->
                e.type == LogType.DSL
                        && e.message.contains("script parsed")));

        events.clear();
        assertThrows(IllegalArgumentException.class,
                () -> TextScript.parse(verbs, "fly"));
        assertTrue(events.stream().anyMatch(e ->
                e.type == LogType.DSL && e.level == LogLevel.ERROR
                        && e.message.contains("script rejected")));

        events.clear();
        verbs.registerNoArgs("shoot", () -> Streams.runOnce(() -> {
        }));
        assertTrue(events.stream().anyMatch(e ->
                e.type == LogType.DSL && e.level == LogLevel.WARN
                        && e.message.contains("re-registered")));
    }

    @Test
    void dslInfoCanBeOptedInWithoutCmd2() {
        Logger.setEnabledTypes(LogType.DSL);
        StreamScheduler scheduler = new StreamScheduler();
        scheduler.schedule(TestCommands.recording("quiet"));
        VerbRegistry verbs = new VerbRegistry()
                .registerNoArgs("shoot", () -> Streams.runOnce(() -> {
                }));
        TextScript.parse(verbs, "shoot");

        assertTrue(events.stream().noneMatch(e -> e.type == LogType.CMD2
                && e.level == LogLevel.INFO));
        assertTrue(events.stream().anyMatch(e -> e.type == LogType.DSL));
    }

    @Test
    void aThrowingSinkNeverBreaksScheduling() {
        Logger.attachSink((type, level, caption, message) -> {
            throw new RuntimeException("sink boom");
        });
        StreamScheduler scheduler = new StreamScheduler();
        TestCommands.Recording command =
                TestCommands.recording("fine").finishesAfter(1);
        assertEquals(ScheduleResult.SCHEDULED, scheduler.schedule(command));
        scheduler.execute();
    }

    @Test
    void legacySinkStillReceivesCaptionAndMessage() {
        List<String> lines = new ArrayList<>();
        Logger.attachSink((caption, message) -> lines.add(caption + ": " + message));
        Logger.info(LogType.CMD2, "cmd2", "hello");
        Logger.warn(LogType.CMD2, "cmd2", "careful");
        assertEquals(2, lines.size());
        assertEquals("cmd2: hello", lines.get(0));
    }
}
