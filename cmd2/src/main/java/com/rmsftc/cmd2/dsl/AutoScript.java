package com.rmsftc.cmd2.dsl;

import com.rmsftc.cmd2.command.Command;
import com.rmsftc.cmd2.command.CommandBase;
import com.rmsftc.cmd2.frp.group.ParallelStreamGroup;
import com.rmsftc.cmd2.frp.Streams;
import com.rmsftc.cmd2.frp.group.ParallelDeadlineStreamGroup;
import com.rmsftc.cmd2.frp.group.ParallelRaceStreamGroup;
import com.rmsftc.cmd2.frp.group.SequentialStreamGroup;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import com.rmsftc.cmd2.frp.Stream;

/**
 * A small builder DSL for autos. Steps are commands or streams (streams
 * are commands in cmd2), composed sequentially by default, with
 * {@link #parallel}, {@link #repeatUntil}, and {@link #timeout} blocks.
 * In Kotlin, use the receiver-lambda form in {@code AutoScriptKt}.
 *
 * <pre>
 * CommandBase auto = AutoScript.script(s -&gt; s
 *         .step(collect(partnerRow))
 *         .step(shooter.shootAll())
 *         .repeatUntil(() -&gt; elapsed() &gt; 24, r -&gt; r
 *                 .step(collect(flower))
 *                 .step(shooter.shootAll()))
 *         .step(park(upper)));
 * </pre>
 */
public class AutoScript {
    private final List<Command> steps = new ArrayList<>();

    public AutoScript step(Command command) {
        steps.add(command);
        return this;
    }

    /**
     * A step from your own verb registry — the same verbs text scripts
     * use, so code scripts and text scripts share one vocabulary:
     * {@code script.verb(verbs, "drive", "2000").verb(verbs, "score")}.
     */
    public AutoScript verb(VerbRegistry verbs, String name, String... args) {
        steps.add(verbs.create(name, args));
        return this;
    }

    public AutoScript parallel(Consumer<AutoScript> block) {
        AutoScript inner = new AutoScript();
        block.accept(inner);
        steps.add(new ParallelStreamGroup(inner.steps.toArray(new Command[0])));
        return this;
    }

    public AutoScript repeatUntil(BooleanSupplier done, Consumer<AutoScript> block) {
        AutoScript inner = new AutoScript();
        block.accept(inner);
        Stream<Boolean> body = new SequentialStreamGroup(inner.steps.toArray(new Command[0]));
        steps.add(body.repeatedly().until(done));
        return this;
    }

    public AutoScript timeout(long millis, Consumer<AutoScript> block) {
        AutoScript inner = new AutoScript();
        block.accept(inner);
        Stream<Boolean> body = new SequentialStreamGroup(inner.steps.toArray(new Command[0]));
        steps.add(body.withTimeout(millis));
        return this;
    }

    public AutoScript race(Consumer<AutoScript> block) {
        AutoScript inner = new AutoScript();
        block.accept(inner);
        steps.add(new ParallelRaceStreamGroup(inner.steps.toArray(new Command[0])));
        return this;
    }

    public AutoScript deadline(Command deadline, Consumer<AutoScript> block) {
        AutoScript inner = new AutoScript();
        block.accept(inner);
        steps.add(new ParallelDeadlineStreamGroup(deadline,
                inner.steps.toArray(new Command[0])));
        return this;
    }

    public AutoScript either(BooleanSupplier condition,
                             Consumer<AutoScript> onTrue,
                             Consumer<AutoScript> onFalse) {
        AutoScript trueBranch = new AutoScript();
        onTrue.accept(trueBranch);
        AutoScript falseBranch = new AutoScript();
        onFalse.accept(falseBranch);
        steps.add(Streams.either(trueBranch.build(), falseBranch.build(), condition));
        return this;
    }

    public AutoScript repeatTimes(int times, Consumer<AutoScript> block) {
        for (int i = 0; i < times; i++) {
            block.accept(this);
        }
        return this;
    }

    public AutoScript waitMs(long millis) {
        steps.add(Streams.waitMs(millis));
        return this;
    }

    public AutoScript waitUntil(BooleanSupplier condition) {
        steps.add(Streams.waitUntil(condition));
        return this;
    }

    public AutoScript runOnce(Runnable action) {
        steps.add(Streams.runOnce(action));
        return this;
    }

    public Stream<Boolean> build() {
        return new SequentialStreamGroup(steps.toArray(new Command[0]));
    }

    public static Stream<Boolean> script(Consumer<AutoScript> block) {
        AutoScript script = new AutoScript();
        block.accept(script);
        return script.build();
    }
}
