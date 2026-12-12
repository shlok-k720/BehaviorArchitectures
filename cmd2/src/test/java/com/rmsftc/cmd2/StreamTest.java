package com.rmsftc.cmd2;

import com.rmsftc.cmd2.dsl.AutoScript;
import com.rmsftc.cmd2.dsl.TextScript;
import com.rmsftc.cmd2.dsl.VerbRegistry;
import com.rmsftc.cmd2.frp.Stream;
import com.rmsftc.cmd2.frp.StreamBuilder;
import com.rmsftc.cmd2.frp.Streams;
import com.rmsftc.cmd2.requirements.Subsystem;
import com.rmsftc.cmd2.scheduler.Scheduler;
import com.rmsftc.cmd2.trigger.Trigger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StreamTest {
    private Scheduler scheduler;

    @BeforeEach
    void setUp() {
        scheduler = Scheduler.getInstance();
        scheduler.cancelAll();
    }

    private void ticks(int n) {
        for (int i = 0; i < n; i++) scheduler.execute();
    }

    @Test
    void streamClaimsSubsystemAndNotifies() {
        Subsystem shooter = new Subsystem("shooter") {};
        double[] velocity = {0};
        List<Double> seen = new ArrayList<>();
        Stream<Double> speed = new StreamBuilder<Double>()
                .source(() -> velocity[0])
                .requiring(shooter)
                .onValue(seen::add)
                .build();
        Stream<Boolean> atSpeed = speed.map(v -> v >= 2800);
        scheduler.schedule(atSpeed);
        ticks(2);
        velocity[0] = 2900;
        ticks(2);
        assertTrue(seen.contains(2900.0));
    }

    @Test
    void operatorsCompose() {
        AtomicInteger value = new AtomicInteger(1);
        Stream<Integer> doubled = Streams.source(value::get).map(v -> v * 2);
        assertEquals(2, doubled.get());
        value.set(5);
        Streams.tick();
        assertEquals(10, doubled.get());
    }

    @Test
    void factorySequenceRuns() {
        AtomicInteger steps = new AtomicInteger();
        scheduler.schedule(Streams.sequence(
                Streams.runOnce(steps::incrementAndGet),
                Streams.runOnce(steps::incrementAndGet)));
        ticks(5);
        assertEquals(2, steps.get());
    }

    @Test
    void triggerFromStream() {
        boolean[] on = {false};
        AtomicInteger fired = new AtomicInteger();
        new Trigger(Streams.source(() -> on[0]))
                .onTrue(Streams.runOnce(fired::incrementAndGet));
        ticks(1);
        on[0] = true;
        ticks(2);
        assertEquals(1, fired.get());
    }

    @Test
    void autoScriptAndTextScript() {
        AtomicInteger steps = new AtomicInteger();
        scheduler.schedule(AutoScript.script(s -> s
                .runOnce(steps::incrementAndGet)
                .parallel(p -> p.runOnce(steps::incrementAndGet))));
        ticks(5);
        assertEquals(2, steps.get());

        VerbRegistry verbs = new VerbRegistry()
                .register("step", args -> Streams.runOnce(steps::incrementAndGet));
        scheduler.schedule(TextScript.parse(verbs, "step\nrepeat 2 {\nstep\n}\n"));
        ticks(8);
        assertEquals(5, steps.get());
    }
}
