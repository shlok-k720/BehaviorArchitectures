package com.rmsftc.cmd2.dsl;

import com.rmsftc.cmd2.command.Command;
import com.rmsftc.cmd2.frp.Stream;
import com.rmsftc.cmd2.frp.Streams;
import com.rmsftc.cmd2.frp.group.ParallelDeadlineStreamGroup;
import com.rmsftc.cmd2.frp.group.ParallelRaceStreamGroup;
import com.rmsftc.cmd2.frp.group.ParallelStreamGroup;
import com.rmsftc.cmd2.frp.group.SequentialStreamGroup;
import com.rmsftc.cmd2.validation.Validate;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * A small builder DSL for autos. Steps are commands or streams (streams
 * are commands in cmd2), composed sequentially by default, with
 * {@link #parallel}, {@link #repeatUntil}, and {@link #timeout} blocks.
 * In Kotlin, use the receiver-lambda form in {@code AutoScriptKt}
 * (and {@code parallelBlock { }} there — see its docs for why plain
 * {@code parallel { }} misleads in Kotlin).
 *
 * <pre>
 * Stream&lt;Boolean&gt; auto = AutoScript.script(s -&gt; s
 *         .step(collect(partnerRow))
 *         .step(shooter.shootAll())
 *         .repeatUntil(() -&gt; elapsed() &gt; 24, r -&gt; r
 *                 .step(collect(flower))
 *                 .step(shooter.shootAll()))
 *         .step(park(upper)));
 * </pre>
 *
 * With a verb registry, code scripts and text scripts share one
 * vocabulary. Bind it once with {@link #using} and then name verbs
 * fluently — typed verbs are validated as each step is added:
 *
 * <pre>
 * Stream&lt;Boolean&gt; auto = AutoScript.using(verbs)
 *         .verb("collect", "partner")
 *         .verb("spinup", "2800")
 *         .verb("shoot")
 *         .build();
 * </pre>
 */
public class AutoScript {
    private final List<Command> steps = new ArrayList<>();
    private final VerbRegistry verbs;

    public AutoScript() {
        this(null);
    }

    private AutoScript(VerbRegistry verbs) {
        this.verbs = verbs;
    }

    /**
     * Starts a script bound to a verb registry, so steps can be added
     * with {@link #verb(String, String...)} without repeating the
     * registry on every line.
     */
    public static AutoScript using(VerbRegistry verbs) {
        return new AutoScript(Validate.notNull(verbs, "AutoScript.using verbs"));
    }

    public AutoScript step(Command command) {
        steps.add(Validate.notNull(command, "AutoScript.step command"));
        return this;
    }

    /** Adds every command in the list as a step, in order. */
    public AutoScript steps(List<? extends Command> commands) {
        Validate.noNulls(commands, "AutoScript.steps commands");
        steps.addAll(commands);
        return this;
    }

    /**
     * A step from the registry bound by {@link #using}:
     * {@code AutoScript.using(verbs).verb("spinup", "2800").verb("shoot")}.
     * Typed verbs are validated here, as the step is added.
     */
    public AutoScript verb(String name, String... args) {
        if (verbs == null) {
            throw new IllegalStateException(
                    "AutoScript.verb(\"" + name + "\") has no verb registry;"
                            + " start with AutoScript.using(verbs), or call"
                            + " verb(verbs, \"" + name + "\", ...) with the registry");
        }
        steps.add(verbs.create(name, args));
        return this;
    }

    /**
     * A step from your own verb registry — the same verbs text scripts
     * use, so code scripts and text scripts share one vocabulary:
     * {@code script.verb(verbs, "drive", "2000").verb(verbs, "score")}.
     * Prefer {@link #using} + {@link #verb(String, String...)} when
     * every step comes from the same registry.
     */
    public AutoScript verb(VerbRegistry verbs, String name, String... args) {
        Validate.notNull(verbs, "AutoScript.verb verbs");
        steps.add(verbs.create(name, args));
        return this;
    }

    /** A nested script sharing this script's verb registry (if any). */
    private AutoScript inner(Consumer<AutoScript> block, String what) {
        Validate.notNull(block, what + " block");
        AutoScript inner = new AutoScript(verbs);
        block.accept(inner);
        return inner;
    }

    public AutoScript parallel(Consumer<AutoScript> block) {
        steps.add(new ParallelStreamGroup(inner(block, "AutoScript.parallel").steps));
        return this;
    }

    /** Adds the list as one parallel step. */
    public AutoScript parallel(List<? extends Command> commands) {
        steps.add(new ParallelStreamGroup(commands));
        return this;
    }

    public AutoScript repeatUntil(BooleanSupplier done, Consumer<AutoScript> block) {
        Validate.notNull(done, "AutoScript.repeatUntil done");
        Stream<Boolean> body = new SequentialStreamGroup(
                inner(block, "AutoScript.repeatUntil").steps);
        steps.add(body.repeatedly().until(done));
        return this;
    }

    public AutoScript timeout(long millis, Consumer<AutoScript> block) {
        Validate.durationMs(millis, "AutoScript.timeout millis");
        Stream<Boolean> body = new SequentialStreamGroup(
                inner(block, "AutoScript.timeout").steps);
        steps.add(body.withTimeout(millis));
        return this;
    }

    public AutoScript race(Consumer<AutoScript> block) {
        steps.add(new ParallelRaceStreamGroup(inner(block, "AutoScript.race").steps));
        return this;
    }

    /** Adds the list as one race step (finishes when the first does). */
    public AutoScript race(List<? extends Command> commands) {
        steps.add(new ParallelRaceStreamGroup(commands));
        return this;
    }

    public AutoScript deadline(Command deadline, Consumer<AutoScript> block) {
        Validate.notNull(deadline, "AutoScript.deadline deadline");
        steps.add(new ParallelDeadlineStreamGroup(deadline,
                inner(block, "AutoScript.deadline").steps));
        return this;
    }

    /** Adds deadline + list as one deadline step. */
    public AutoScript deadline(Command deadline, List<? extends Command> commands) {
        steps.add(new ParallelDeadlineStreamGroup(deadline, commands));
        return this;
    }

    public AutoScript either(BooleanSupplier condition,
                             Consumer<AutoScript> onTrue,
                             Consumer<AutoScript> onFalse) {
        Validate.notNull(condition, "AutoScript.either condition");
        AutoScript trueBranch = inner(onTrue, "AutoScript.either onTrue");
        AutoScript falseBranch = inner(onFalse, "AutoScript.either onFalse");
        steps.add(Streams.either(trueBranch.build(), falseBranch.build(), condition));
        return this;
    }

    public AutoScript repeatTimes(int times, Consumer<AutoScript> block) {
        Validate.count(times, "AutoScript.repeatTimes times");
        Validate.notNull(block, "AutoScript.repeatTimes block");
        for (int i = 0; i < times; i++) {
            block.accept(this);
        }
        return this;
    }

    public AutoScript waitMs(long millis) {
        steps.add(Streams.waitMs(millis));
        return this;
    }

    /** Seconds form of {@link #waitMs(long)}: {@code waitSeconds(0.5)}. */
    public AutoScript waitSeconds(double seconds) {
        steps.add(Streams.waitSeconds(seconds));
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
        return new SequentialStreamGroup(steps);
    }

    public static Stream<Boolean> script(Consumer<AutoScript> block) {
        Validate.notNull(block, "AutoScript.script block");
        AutoScript script = new AutoScript();
        block.accept(script);
        return script.build();
    }

    /** Like {@link #script(Consumer)}, with a verb registry bound. */
    public static Stream<Boolean> script(VerbRegistry verbs, Consumer<AutoScript> block) {
        Validate.notNull(block, "AutoScript.script block");
        AutoScript script = using(verbs);
        block.accept(script);
        return script.build();
    }
}
