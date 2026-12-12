package com.rmsftc.cmd2.dsl;

import com.rmsftc.cmd2.command.Command;
import com.rmsftc.cmd2.command.CommandBase;
import com.rmsftc.cmd2.group.ParallelCommandGroup;
import com.rmsftc.cmd2.group.SequentialCommandGroup;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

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

    public AutoScript parallel(Consumer<AutoScript> block) {
        AutoScript inner = new AutoScript();
        block.accept(inner);
        steps.add(new ParallelCommandGroup(inner.steps.toArray(new Command[0])));
        return this;
    }

    public AutoScript repeatUntil(BooleanSupplier done, Consumer<AutoScript> block) {
        AutoScript inner = new AutoScript();
        block.accept(inner);
        com.rmsftc.cmd2.frp.Stream<Boolean> body = new SequentialCommandGroup(inner.steps.toArray(new Command[0]));
        steps.add(body.repeatedly().until(done));
        return this;
    }

    public AutoScript timeout(long millis, Consumer<AutoScript> block) {
        AutoScript inner = new AutoScript();
        block.accept(inner);
        com.rmsftc.cmd2.frp.Stream<Boolean> body = new SequentialCommandGroup(inner.steps.toArray(new Command[0]));
        steps.add(body.withTimeout(millis));
        return this;
    }

    public com.rmsftc.cmd2.frp.Stream<Boolean> build() {
        return new SequentialCommandGroup(steps.toArray(new Command[0]));
    }

    public static com.rmsftc.cmd2.frp.Stream<Boolean> script(Consumer<AutoScript> block) {
        AutoScript script = new AutoScript();
        block.accept(script);
        return script.build();
    }
}
