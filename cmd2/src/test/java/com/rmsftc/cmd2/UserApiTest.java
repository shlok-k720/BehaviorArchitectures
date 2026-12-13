package com.rmsftc.cmd2;

import com.rmsftc.cmd2.TestCommands.Recording;
import com.rmsftc.cmd2.behavior.EndCondition;
import com.rmsftc.cmd2.command.Command;
import com.rmsftc.cmd2.command.CommandBase;
import com.rmsftc.cmd2.command.CommandBuilder;
import com.rmsftc.cmd2.dsl.AutoScript;
import com.rmsftc.cmd2.dsl.TextScript;
import com.rmsftc.cmd2.dsl.VerbRegistry;
import com.rmsftc.cmd2.frp.Stream;
import com.rmsftc.cmd2.frp.Streams;
import com.rmsftc.cmd2.priority.Priority;
import com.rmsftc.cmd2.requirements.Subsystem;
import com.rmsftc.cmd2.requirements.Token;
import com.rmsftc.cmd2.scheduler.Scheduler;
import com.rmsftc.cmd2.trigger.Trigger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

import static com.rmsftc.cmd2.TestCommands.recording;
import static com.rmsftc.cmd2.TestCommands.token;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Tests for the user-API pass: covariant config, factories, typed verbs. */
class UserApiTest {
    private Scheduler scheduler;

    @BeforeEach
    void setUp() {
        scheduler = Scheduler.getInstance();
        scheduler.reset();
    }

    private void ticks(int n) {
        for (int i = 0; i < n; i++) scheduler.execute();
    }

    private static void assertMessageContains(Runnable action, String... parts) {
        IllegalArgumentException error =
                assertThrows(IllegalArgumentException.class, action::run);
        for (String part : parts) {
            assertTrue(error.getMessage().contains(part),
                    "message '" + error.getMessage() + "' should contain '" + part + "'");
        }
    }

    // ---- covariant fluent config -----------------------------------

    @Test
    void streamConfigChainKeepsStreamType() {
        Token shooter = token("shooter");
        AtomicInteger runs = new AtomicInteger();
        // No cast: withName/withPriority/requiring all return Stream<Boolean>.
        Stream<Boolean> spin = Streams.run(runs::incrementAndGet)
                .withName("spinup")
                .withPriority(5)
                .requiring(shooter);
        assertEquals("spinup", spin.getName());
        assertEquals(5, spin.priority().getValue());
        assertTrue(spin.getRequirements().contains(shooter));
        scheduler.schedule(spin);
        ticks(2);
        assertEquals(2, runs.get());
        scheduler.cancel(spin);
    }

    @Test
    void subclassConfigChainKeepsSubclassType() {
        Token arm = token("arm");
        Recording command = recording("a")
                .withName("renamed")
                .withPriority(new Priority(3))
                .requiring(arm);
        assertEquals("renamed", command.getName());
        assertEquals(3, command.priority().getValue());
        assertTrue(command.getRequirements().contains(arm));
        assertSame(command, command.requiring(token("drive")));
        assertEquals(2, command.getRequirements().size());
    }

    // ---- runUntil / runFor / waitSeconds ----------------------------

    @Test
    void runUntilRunsActionUntilCondition() {
        AtomicInteger runs = new AtomicInteger();
        Stream<Boolean> command = Streams.runUntil(
                runs::incrementAndGet, () -> runs.get() >= 3, token("shooter"));
        assertTrue(command.getRequirements().contains(token("shooter")));
        scheduler.schedule(command);
        ticks(5);
        assertEquals(3, runs.get());
        assertFalse(command.isScheduled());
    }

    @Test
    void runForZeroRunsOnceAndFinishes() {
        AtomicInteger runs = new AtomicInteger();
        scheduler.schedule(Streams.runFor(runs::incrementAndGet, 0));
        ticks(3);
        assertEquals(1, runs.get());
    }

    @Test
    void waitSecondsZeroFinishesAndNegativeIsRejected() {
        AtomicInteger after = new AtomicInteger();
        scheduler.schedule(Streams.waitSeconds(0)
                .andThen(Streams.runOnce(after::incrementAndGet)));
        ticks(4);
        assertEquals(1, after.get());
        assertMessageContains(() -> Streams.waitSeconds(-0.5),
                "waitSeconds", "-0.5", "0.5");
        assertMessageContains(() -> Streams.runForSeconds(() -> {
        }, Double.NaN), "runForSeconds", "NaN");
    }

    // ---- list-based groups ------------------------------------------

    @Test
    void listGroupsRunWithoutToArray() {
        List<String> order = new ArrayList<>();
        List<Command> steps = Arrays.asList(
                Streams.runOnce(() -> order.add("a")),
                Streams.runOnce(() -> order.add("b")));
        scheduler.schedule(Streams.sequence(steps));
        ticks(4);
        assertEquals(Arrays.asList("a", "b"), order);

        AtomicInteger parallelRuns = new AtomicInteger();
        scheduler.schedule(Streams.parallel(Arrays.asList(
                Streams.runOnce(parallelRuns::incrementAndGet),
                Streams.runOnce(parallelRuns::incrementAndGet))));
        ticks(3);
        assertEquals(2, parallelRuns.get());

        scheduler.schedule(Streams.race(Collections.singletonList(
                Streams.runOnce(parallelRuns::incrementAndGet))));
        ticks(3);
        assertEquals(3, parallelRuns.get());

        Recording deadline = recording("deadline").finishesAfter(1);
        Recording other = recording("other");
        scheduler.schedule(Streams.deadline(deadline,
                Collections.singletonList(other)));
        ticks(2);
        assertEquals(Collections.singletonList(EndCondition.INTERRUPTED), other.ends);
    }

    @Test
    void decoratorListForms() {
        AtomicInteger runs = new AtomicInteger();
        Stream<Boolean> command = Streams.runOnce(runs::incrementAndGet)
                .andThen(Collections.singletonList(
                        Streams.runOnce(runs::incrementAndGet)));
        scheduler.schedule(command);
        ticks(4);
        assertEquals(2, runs.get());
    }

    // ---- boolean combinators ----------------------------------------

    @Test
    void booleanCombinatorsCombineValuesAndRequirements() {
        boolean[] a = {true};
        boolean[] b = {false};
        Token arm = token("arm");
        Stream<Boolean> aStream = Streams.source(() -> a[0]).requiring(arm);
        Stream<Boolean> bStream = Streams.source(() -> b[0]);

        assertFalse(Streams.and(aStream, bStream).get());
        assertTrue(Streams.or(aStream, bStream).get());
        assertTrue(Streams.xor(aStream, bStream).get());
        assertFalse(Streams.not(aStream).get());
        assertTrue(Streams.and().get());
        assertFalse(Streams.or().get());
        assertTrue(Streams.and(Arrays.asList(aStream, Streams.constant(true))).get());
        assertTrue(Streams.and(aStream, bStream).getRequirements().contains(arm));
        assertTrue(Streams.not(aStream).getRequirements().contains(arm));

        b[0] = true;
        Streams.tick();
        assertTrue(Streams.and(aStream, bStream).get());
        assertFalse(Streams.xor(aStream, bStream).get());
    }

    // ---- SelectBuilder ----------------------------------------------

    private enum Side {LEFT, RIGHT}

    @Test
    void selectBuilderPicksOptionAndOtherwise() {
        List<String> ran = new ArrayList<>();
        Side[] side = {Side.LEFT};
        Stream<Boolean> left = Streams.selectBuilder(() -> side[0])
                .option(Side.LEFT, Streams.runOnce(() -> ran.add("left")))
                .option(Side.RIGHT, Streams.runOnce(() -> ran.add("right")))
                .otherwise(Streams.runOnce(() -> ran.add("park")))
                .named("sideSelect")
                .build();
        assertEquals("sideSelect", left.getName());
        scheduler.schedule(left);
        ticks(3);
        assertEquals(Collections.singletonList("left"), ran);

        // Unknown key (null from the selector) runs the fallback.
        Stream<Boolean> fallback = Streams.<Side>selectBuilder(() -> null)
                .option(Side.LEFT, Streams.runOnce(() -> ran.add("left2")))
                .otherwise(Streams.runOnce(() -> ran.add("park")))
                .build();
        scheduler.schedule(fallback);
        ticks(3);
        assertEquals(Arrays.asList("left", "park"), ran);
    }

    @Test
    void selectBuilderRejectsMistakesEagerly() {
        assertMessageContains(() -> Streams.selectBuilder(() -> Side.LEFT)
                        .option(Side.LEFT, Streams.none())
                        .option(Side.LEFT, Streams.none()),
                "already has an option", "LEFT");
        assertThrows(IllegalStateException.class,
                () -> Streams.selectBuilder().otherwise(Streams.none()).build());
        assertThrows(IllegalStateException.class,
                () -> Streams.selectBuilder(() -> Side.LEFT).build());
        assertMessageContains(() -> Streams.selectBuilder(() -> Side.LEFT)
                .option(null, Streams.none()), "key must not be null");
    }

    // ---- subsystem factories ----------------------------------------

    @Test
    void subsystemFactoriesAutoRequire() {
        class Intake extends Subsystem {
            final AtomicInteger runs = new AtomicInteger();

            Intake() {
                super("intakeApi");
            }

            Stream<Boolean> intake() {
                return run(runs::incrementAndGet);
            }

            Stream<Boolean> eject() {
                return runOnce(runs::incrementAndGet);
            }

            Stream<Boolean> spinUntil() {
                return runUntil(runs::incrementAndGet, () -> runs.get() >= 2);
            }
        }
        Intake intake = new Intake();
        Stream<Boolean> run = intake.intake();
        assertTrue(run.getRequirements().contains(intake));
        assertTrue(intake.eject().getRequirements().contains(intake));
        assertTrue(intake.spinUntil().getRequirements().contains(intake));
        scheduler.schedule(run);
        ticks(2);
        assertEquals(2, intake.runs.get());
        scheduler.cancel(run);
    }

    @Test
    void setDefaultCommandMustRequireSubsystem() {
        Subsystem shooter = new Subsystem("shooterApi") {
        };
        assertMessageContains(() -> shooter.setDefaultCommand(Streams.idle()),
                "does not require subsystem", "shooterApi", "requiring");
    }

    // ---- trigger fresh bindings -------------------------------------

    @Test
    void onTrueFreshBuildsNewInstancePerEdge() {
        boolean[] on = {false};
        AtomicInteger built = new AtomicInteger();
        AtomicInteger ran = new AtomicInteger();
        new Trigger(() -> on[0]).onTrueFresh(() -> {
            built.incrementAndGet();
            return Streams.runOnce(ran::incrementAndGet);
        });
        ticks(1);
        on[0] = true;
        ticks(2);
        on[0] = false;
        ticks(1);
        on[0] = true;
        ticks(2);
        assertEquals(2, built.get());
        assertEquals(2, ran.get());
    }

    @Test
    void whileTrueFreshCancelsTheInstanceItBuilt() {
        boolean[] on = {false};
        List<Recording> built = new ArrayList<>();
        new Trigger(() -> on[0]).whileTrueFresh(() -> {
            Recording command = recording("fresh" + built.size());
            built.add(command);
            return command;
        });
        on[0] = true;
        ticks(2);
        assertEquals(1, built.size());
        assertTrue(built.get(0).isScheduled());
        on[0] = false;
        ticks(1);
        assertEquals(Collections.singletonList(EndCondition.INTERRUPTED),
                built.get(0).ends);
        on[0] = true;
        ticks(2);
        assertEquals(2, built.size());
        assertTrue(built.get(1).isScheduled());
    }

    @Test
    void onFalseAndOnChangeFresh() {
        boolean[] on = {true};
        AtomicInteger falseBuilt = new AtomicInteger();
        AtomicInteger changeBuilt = new AtomicInteger();
        Trigger trigger = new Trigger(() -> on[0]);
        trigger.onFalseFresh(() -> Streams.runOnce(falseBuilt::incrementAndGet));
        trigger.onChangeFresh(() -> Streams.runOnce(changeBuilt::incrementAndGet));
        on[0] = false;
        ticks(2);
        on[0] = true;
        ticks(2);
        assertEquals(1, falseBuilt.get());
        assertEquals(2, changeBuilt.get());
    }

    @Test
    void toggleFreshBuildsThenCancels() {
        boolean[] on = {false};
        List<Recording> built = new ArrayList<>();
        new Trigger(() -> on[0]).toggleOnTrueFresh(() -> {
            Recording command = recording("toggle" + built.size());
            built.add(command);
            return command;
        });
        on[0] = true;
        ticks(1);
        on[0] = false;
        ticks(1);
        assertEquals(1, built.size());
        assertTrue(built.get(0).isScheduled());
        on[0] = true;
        ticks(1);
        assertEquals(1, built.size());
        assertFalse(built.get(0).isScheduled());
        on[0] = false;
        ticks(1);
        on[0] = true;
        ticks(1);
        assertEquals(2, built.size());
    }

    @Test
    void multiPressFreshAndValidation() {
        boolean[] on = {false};
        AtomicInteger built = new AtomicInteger();
        Trigger trigger = new Trigger(() -> on[0]);
        trigger.multiPressFresh(2, 10_000,
                () -> Streams.runOnce(built::incrementAndGet));
        on[0] = true;
        ticks(1);
        on[0] = false;
        ticks(1);
        assertEquals(0, built.get());
        on[0] = true;
        ticks(2);
        assertEquals(1, built.get());
        assertMessageContains(() -> trigger.multiPress(0, 100, Streams.none()),
                "multiPress presses", "0");
        assertMessageContains(() -> trigger.multiPressFresh(2, -1, Streams::none),
                "windowMs", "-1");
    }

    // ---- typed verbs --------------------------------------------------

    private VerbRegistry typedVerbs(AtomicInteger rpm, List<String> seen) {
        return new VerbRegistry()
                .registerInt("spinup", value -> {
                    rpm.set(value);
                    return Streams.none();
                })
                .registerDouble("drive", value -> {
                    seen.add("drive:" + value);
                    return Streams.none();
                })
                .registerBoolean("claw", value -> {
                    seen.add("claw:" + value);
                    return Streams.none();
                })
                .registerString("collect", where -> {
                    seen.add("collect:" + where);
                    return Streams.none();
                })
                .registerNoArgs("shoot", () -> {
                    seen.add("shoot");
                    return Streams.none();
                });
    }

    @Test
    void typedVerbCheckReportsBadArgumentWithLineNumber() {
        VerbRegistry verbs = typedVerbs(new AtomicInteger(), new ArrayList<>());
        List<String> problems = TextScript.check(verbs, "shoot\nspinup fast\n");
        assertEquals(1, problems.size());
        assertTrue(problems.get(0).contains("line 2"), problems.get(0));
        assertTrue(problems.get(0).contains("spinup"), problems.get(0));
        assertTrue(problems.get(0).contains("integer"), problems.get(0));
        assertTrue(problems.get(0).contains("fast"), problems.get(0));
        // parse refuses the same script, before any factory runs.
        assertThrows(IllegalArgumentException.class,
                () -> TextScript.parse(verbs, "spinup fast"));
    }

    @Test
    void typedVerbsParseValues() {
        AtomicInteger rpm = new AtomicInteger();
        List<String> seen = new ArrayList<>();
        VerbRegistry verbs = typedVerbs(rpm, seen);
        String script = "spinup 2800\ndrive 1.5\nclaw true\ncollect partner\nshoot\n";
        assertTrue(TextScript.check(verbs, script).isEmpty());
        scheduler.schedule(TextScript.parse(verbs, script));
        ticks(8);
        assertEquals(2800, rpm.get());
        assertEquals(Arrays.asList("drive:1.5", "claw:true", "collect:partner", "shoot"),
                seen);
        assertEquals(VerbRegistry.ArgType.INT, verbs.argType("spinup"));
        assertEquals(VerbRegistry.ArgType.NONE, verbs.argType("shoot"));
    }

    @Test
    void typedVerbCheckCatchesArityAndBadValues() {
        VerbRegistry verbs = typedVerbs(new AtomicInteger(), new ArrayList<>());
        assertTrue(TextScript.check(verbs, "spinup").get(0).contains("got none"));
        assertTrue(TextScript.check(verbs, "spinup 1 2").get(0).contains("got 2"));
        assertTrue(TextScript.check(verbs, "shoot now").get(0)
                .contains("takes no arguments"));
        assertTrue(TextScript.check(verbs, "claw yes").get(0)
                .contains("true or false"));
        assertTrue(TextScript.check(verbs, "drive NaN").get(0).contains("number"));
        assertTrue(TextScript.check(verbs, "collect").get(0).contains("one word"));
        // create() validates the same way, without TextScript.
        assertMessageContains(() -> verbs.create("spinup", "fast"),
                "spinup", "integer", "fast");
    }

    // ---- AutoScript.using --------------------------------------------

    @Test
    void autoScriptUsingVerbsFluently() {
        AtomicInteger rpm = new AtomicInteger();
        List<String> seen = new ArrayList<>();
        VerbRegistry verbs = typedVerbs(rpm, seen);
        Stream<Boolean> auto = AutoScript.using(verbs)
                .verb("collect", "partner")
                .verb("spinup", "2800")
                .verb("shoot")
                .build();
        scheduler.schedule(auto);
        ticks(6);
        assertEquals(2800, rpm.get());
        assertEquals(Arrays.asList("collect:partner", "shoot"), seen);
        // Typed validation happens as the step is added.
        assertMessageContains(() -> AutoScript.using(verbs).verb("spinup", "fast"),
                "integer", "fast");
        // verb(name) without a bound registry explains the fix.
        IllegalStateException error = assertThrows(IllegalStateException.class,
                () -> new AutoScript().verb("shoot"));
        assertTrue(error.getMessage().contains("AutoScript.using(verbs)"),
                error.getMessage());
    }

    @Test
    void autoScriptNestedBlocksShareVerbsAndListForms() {
        List<String> seen = new ArrayList<>();
        VerbRegistry verbs = typedVerbs(new AtomicInteger(), seen);
        Stream<Boolean> auto = AutoScript.script(verbs, s -> s
                .parallel(p -> p.verb("shoot").verb("collect", "flower"))
                .waitSeconds(0)
                .verb("shoot"));
        scheduler.schedule(auto);
        ticks(8);
        assertEquals(3, seen.size());
        assertTrue(seen.contains("collect:flower"));
    }

    // ---- CommandBuilder ----------------------------------------------

    @Test
    void commandBuilderRequiringAccumulates() {
        Token arm = token("arm");
        Token drive = token("drive");
        CommandBase<?> command = new CommandBuilder()
                .named("built")
                .requiring(arm)
                .requiring(drive)
                .requiring(Collections.singletonList(token("claw")))
                .build();
        assertEquals("built", command.getName());
        assertEquals(3, command.getRequirements().size());
        assertTrue(command.getRequirements().contains(arm));
        assertTrue(command.getRequirements().contains(drive));
    }

    @Test
    @SuppressWarnings("deprecation")
    void commandBuilderSetNameStillWorks() {
        CommandBase<?> command = new CommandBuilder().setName("old").build();
        assertEquals("old", command.getName());
    }

    // ---- untilTrue ----------------------------------------------------

    @Test
    void untilTrueInterruptsWhenConditionHolds() {
        boolean[] done = {false};
        AtomicInteger runs = new AtomicInteger();
        Stream<Boolean> command = Streams.run(runs::incrementAndGet)
                .untilTrue(() -> done[0]);
        scheduler.schedule(command);
        ticks(2);
        done[0] = true;
        ticks(2);
        assertFalse(command.isScheduled());
        assertTrue(runs.get() >= 2);
    }

    // ---- eager validation messages ------------------------------------

    @Test
    void validationNamesValueAndFix() {
        assertMessageContains(() -> Streams.waitMs(-500),
                "waitMs", "-500", "0 or more");
        assertMessageContains(() -> Streams.run(null), "run action", "null");
        assertMessageContains(() -> Streams.none().withName("  "),
                "withName", "blank");
        assertMessageContains(() -> Streams.none().withName(null), "withName", "null");
        assertMessageContains(() -> Token.of(""), "Token.of", "blank");
        assertMessageContains(() -> Streams.sequence(Arrays.asList(
                        Streams.none(), null)),
                "children[1]", "null");
        assertMessageContains(() -> Streams.constant(1).take(-1), "take count", "-1");
        assertMessageContains(() -> Streams.constant(1).debounce(-5),
                "debounce", "-5");
        assertMessageContains(() -> new AutoScript().repeatTimes(-2, s -> {
        }), "repeatTimes", "-2");
        assertMessageContains(() -> Streams.none().withTimeout(-1),
                "withTimeout", "-1");
        assertMessageContains(() -> new Trigger((BooleanSupplier) null),
                "Trigger condition", "null");
        assertMessageContains(() -> new VerbRegistry().registerInt(" ", rpm -> Streams.none()),
                "registerInt", "blank");
    }

    @Test
    void priorityValueSemantics() {
        assertEquals(new Priority(5), new Priority(5));
        assertEquals(new Priority(5).hashCode(), new Priority(5).hashCode());
        assertMessageContains(() -> new Priority(1).compareTo(null),
                "compareTo", "null");
    }
}
