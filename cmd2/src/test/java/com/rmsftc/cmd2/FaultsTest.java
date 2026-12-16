package com.rmsftc.cmd2;

import com.rmsftc.cmd2.behavior.ScheduleResult;
import com.rmsftc.cmd2.frp.Stream;
import com.rmsftc.cmd2.frp.Streams;
import com.rmsftc.cmd2.logging.Fault;
import com.rmsftc.cmd2.logging.Faults;
import com.rmsftc.cmd2.requirements.Token;
import com.rmsftc.cmd2.scheduler.StreamScheduler;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Named faults: rejections raise, the next accept clears. */
class FaultsTest {

    private final List<String> raised = new ArrayList<>();
    private final List<Fault> cleared = new ArrayList<>();

    private void capture() {
        Faults.setSink(new Faults.Sink() {
            @Override
            public void raise(Fault fault, String detail) {
                raised.add(fault + ": " + detail);
            }

            @Override
            public void clear(Fault fault) {
                cleared.add(fault);
            }
        });
    }

    @AfterEach
    void restore() {
        Faults.setSink(null);
    }

    @Test
    void rejectionRaisesAndNextAcceptClears() {
        capture();
        StreamScheduler scheduler = new StreamScheduler();
        Token arm = Token.of("arm");
        Stream<Boolean> holder =
                Streams.run(() -> { }).requiring(arm).withName("holder");
        holder.withPriority(10);
        assertEquals(ScheduleResult.SCHEDULED, scheduler.schedule(holder));

        assertEquals(ScheduleResult.REJECTED, scheduler.schedule(
                Streams.run(() -> { }).requiring(arm).withName("junior")));
        assertEquals(1, raised.size());
        assertTrue(raised.get(0).startsWith("COMMAND_REJECTED: junior"),
                raised.toString());

        assertEquals(ScheduleResult.ALREADY_RUNNING,
                scheduler.schedule(holder));
        assertEquals(2, raised.size());

        int clearsBefore = cleared.size();
        assertEquals(ScheduleResult.SCHEDULED, scheduler.schedule(
                Streams.runOnce(() -> { }).withName("free")));
        assertEquals(clearsBefore + 1, cleared.size());
        assertEquals(Fault.COMMAND_REJECTED,
                cleared.get(cleared.size() - 1));
    }

    @Test
    void throwingSinkNeverBreaksScheduling() {
        Faults.setSink(new Faults.Sink() {
            @Override
            public void raise(Fault fault, String detail) {
                throw new RuntimeException("sink boom");
            }

            @Override
            public void clear(Fault fault) {
                throw new RuntimeException("sink boom");
            }
        });
        StreamScheduler scheduler = new StreamScheduler();
        Token arm = Token.of("arm");
        Stream<Boolean> holder =
                Streams.run(() -> { }).requiring(arm).withName("holder");
        holder.withPriority(10);
        assertEquals(ScheduleResult.SCHEDULED, scheduler.schedule(holder));
        assertEquals(ScheduleResult.REJECTED, scheduler.schedule(
                Streams.run(() -> { }).requiring(arm).withName("junior")));
    }
}
