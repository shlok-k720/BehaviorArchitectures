package com.rmsftc.cmd2;

import com.rmsftc.cmd2.behavior.CommandLifecycle;
import com.rmsftc.cmd2.command.Command;
import com.rmsftc.cmd2.dsl.AutoScript;
import com.rmsftc.cmd2.dsl.ScriptEditor;
import com.rmsftc.cmd2.dsl.ScriptSyntax;
import com.rmsftc.cmd2.dsl.TextScript;
import com.rmsftc.cmd2.dsl.VerbRegistry;
import com.rmsftc.cmd2.frp.Stream;
import com.rmsftc.cmd2.frp.Streams;
import com.rmsftc.cmd2.scheduler.Scheduler;
import com.rmsftc.cmd2.scheduler.StreamScheduler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.io.FileWriter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TextScriptTest {
    private StreamScheduler scheduler;
    private AtomicInteger factoryCalls;
    private AtomicInteger ran;
    private List<String> seenArgs;
    private VerbRegistry verbs;

    @BeforeEach
    void setUp() {
        Scheduler.getInstance().reset();
        scheduler = new StreamScheduler();
        factoryCalls = new AtomicInteger();
        ran = new AtomicInteger();
        seenArgs = new ArrayList<>();
        verbs = new VerbRegistry()
                .register("step", args -> {
                    factoryCalls.incrementAndGet();
                    seenArgs.addAll(Arrays.asList(args));
                    return Streams.runOnce(ran::incrementAndGet);
                })
                .register("shoot", args -> {
                    factoryCalls.incrementAndGet();
                    return Streams.runOnce(ran::incrementAndGet);
                });
    }

    private void run(Stream<Boolean> script, int ticks) {
        scheduler.schedule(script);
        for (int i = 0; i < ticks; i++) scheduler.execute();
    }

    @Test
    void parsesVerbsArgsCommentsAndBlanks() {
        String script = "# heading\n\nstep partner row # trailing\nshoot\n";
        assertTrue(TextScript.check(verbs, script).isEmpty());
        run(TextScript.parse(verbs, script), 4);
        assertEquals(2, factoryCalls.get());
        assertEquals(2, ran.get());
        assertEquals(Arrays.asList("partner", "row"), seenArgs);
    }

    @Test
    void waitAndParallelBlocks() {
        String script = "wait 0\nparallel {\nstep\nshoot\n}\nstep\n";
        assertTrue(TextScript.check(verbs, script).isEmpty());
        run(TextScript.parse(verbs, script), 6);
        assertEquals(3, ran.get());
    }

    @Test
    void blockOpenWithoutSpace() {
        String script = "parallel{\nstep\n}\nrepeat 2{\nshoot\n}\n";
        assertTrue(TextScript.check(verbs, script).isEmpty());
        run(TextScript.parse(verbs, script), 8);
        assertEquals(3, ran.get());
        assertEquals(3, factoryCalls.get());
    }

    @Test
    void repeatInvokesFactoriesExactlyNTimes() {
        String script = "repeat 3 {\nstep\nshoot\n}\n";
        run(TextScript.parse(verbs, script), 10);
        assertEquals(6, factoryCalls.get());
        assertEquals(6, ran.get());
    }

    @Test
    void nestedRepeatFactoryCount() {
        String script = "repeat 2 {\nrepeat 2 {\nstep\n}\nshoot\n}\n";
        run(TextScript.parse(verbs, script), 12);
        // step: 2*2, shoot: 2
        assertEquals(6, factoryCalls.get());
        assertEquals(6, ran.get());
    }

    @Test
    void repeatParallelInside() {
        String script = "repeat 2 {\nparallel {\nstep\nshoot\n}\n}\n";
        run(TextScript.parse(verbs, script), 8);
        assertEquals(4, factoryCalls.get());
        assertEquals(4, ran.get());
    }

    @Test
    void repeatZeroInvokesNothingButStillChecksInside() {
        String script = "repeat 0 {\nstep\n}\nshoot\n";
        assertTrue(TextScript.check(verbs, script).isEmpty());
        run(TextScript.parse(verbs, script), 4);
        assertEquals(1, factoryCalls.get());
        assertEquals(1, ran.get());

        String badInside = "repeat 0 {\nnope\n}\n";
        assertFalse(TextScript.check(verbs, badInside).isEmpty());
        assertThrows(IllegalArgumentException.class,
                () -> TextScript.parse(verbs, badInside));
    }

    @Test
    void emptyScriptFinishes() {
        Stream<Boolean> script = TextScript.parse(verbs, "# only a comment\n");
        run(script, 1);
        assertEquals(CommandLifecycle.FINISHED, scheduler.getLifecycle(script));
    }

    @Test
    void checkReportsEachProblemWithLineNumber() {
        assertProblem("step\nnope x\n", "line 2", "unknown verb");
        assertProblem("wait -5\n", "line 1", "negative");
        assertProblem("repeat -1 {\nstep\n}\n", "line 1", "negative");
        assertProblem("wait\n", "line 1", "milliseconds");
        assertProblem("wait soon\n", "line 1", "milliseconds");
        assertProblem("repeat {\nstep\n}\n", "line 1", "count");
        assertProblem("repeat many {\nstep\n}\n", "line 1", "count");
        assertProblem("parallel\nstep\n}\n", "line 1", "block-open");
        assertProblem("repeat 2\nstep\n}\n", "line 1", "block-open");
        assertProblem("parallel extra {\nstep\n}\n", "line 1", "trailing");
        assertProblem("repeat 2 extra {\nstep\n}\n", "line 1", "trailing");
        assertProblem("wait 5 extra\n", "line 1", "trailing");
        assertProblem("}\n", "line 1", "no open block");
        assertProblem("parallel {\nstep\n", "line 1", "unclosed");
        assertProblem("step {\n}\n", "line 1", "unexpected");
        assertProblem("parallel {\nstep\n} extra\n", "line 3", "trailing");
    }

    private void assertProblem(String script, String linePart, String messagePart) {
        List<String> problems = TextScript.check(verbs, script);
        assertFalse(problems.isEmpty(), "expected problems for: " + script);
        boolean found = false;
        for (String problem : problems) {
            if (problem.contains(linePart) && problem.contains(messagePart)) {
                found = true;
            }
        }
        assertTrue(found, "expected '" + linePart + "' + '" + messagePart
                + "' in " + problems);
    }

    @Test
    void checkAndParseAgreeOnInvalidScripts() {
        String[] invalid = {
                "nope\n",
                "wait -1\n",
                "repeat -2 {\nstep\n}\n",
                "parallel\nstep\n}\n",
                "repeat 2\nstep\n}\n",
                "parallel x {\nstep\n}\n",
                "wait 1 2\n",
                "}\n",
                "parallel {\nstep\n",
                "repeat 2 {\nparallel {\nstep\n}\n",
        };
        for (String script : invalid) {
            List<String> problems = TextScript.check(verbs, script);
            assertFalse(problems.isEmpty(), script);
            int callsBefore = factoryCalls.get();
            IllegalArgumentException error = assertThrows(
                    IllegalArgumentException.class,
                    () -> TextScript.parse(verbs, script));
            assertTrue(error.getMessage().contains("line "),
                    error.getMessage());
            // Factories are never invoked for an invalid script.
            assertEquals(callsBefore, factoryCalls.get());
        }
    }

    @Test
    void checkAndParseAgreeOnValidScripts() {
        String[] valid = {
                "step\n",
                "wait 0\nstep a b\n",
                "parallel {\nstep\nshoot\n}\n",
                "repeat 2 {\nstep\n}\n",
                "repeat 0 {\nstep\n}\n",
                "# comment\n\nstep # trailing\n",
        };
        for (String script : valid) {
            assertTrue(TextScript.check(verbs, script).isEmpty(), script);
            TextScript.parse(verbs, script);
        }
    }

    @Test
    void parseErrorLineNumbersSkipCommentsAndBlanks() {
        String script = "# one\n\nstep\nwait -3\n";
        IllegalArgumentException error = assertThrows(
                IllegalArgumentException.class, () -> TextScript.parse(verbs, script));
        assertTrue(error.getMessage().contains("line 4"), error.getMessage());
    }

    @Test
    void unclosedNestedBlocksReportBothLines() {
        List<String> problems = TextScript.check(verbs,
                "parallel {\nrepeat 2 {\nstep\n");
        assertEquals(2, problems.size());
        assertTrue(problems.get(0).contains("line 1"));
        assertTrue(problems.get(1).contains("line 2"));
    }

    @Test
    void verbFactoryFailureWrappedWithLineNumber() {
        VerbRegistry failing = new VerbRegistry().register("boom", args -> {
            throw new IllegalStateException("nope");
        });
        IllegalArgumentException error = assertThrows(
                IllegalArgumentException.class,
                () -> TextScript.parse(failing, "boom now\n"));
        assertTrue(error.getMessage().contains("line 1"), error.getMessage());
        assertTrue(error.getMessage().contains("boom"), error.getMessage());
    }

    @Test
    void customSyntax() {
        ScriptSyntax syntax = ScriptSyntax.builder()
                .comment("//")
                .parallelKeyword("together")
                .repeatKeyword("again")
                .waitKeyword("pause")
                .blockOpen("[")
                .blockClose("]")
                .argSeparator(",")
                .build();
        String script = "// hi\npause,0\nagain,2,[\nstep,x\n]\n";
        assertTrue(TextScript.check(verbs, syntax, script).isEmpty(),
                TextScript.check(verbs, syntax, script).toString());
        run(TextScript.parse(verbs, syntax, script), 6);
        assertEquals(2, ran.get());
        assertEquals(Arrays.asList("x", "x"), seenArgs);

        assertFalse(TextScript.check(verbs, syntax, "pause,-1\n").isEmpty());
        assertFalse(TextScript.check(verbs, syntax, "together\nstep\n]\n").isEmpty());
    }

    @Test
    void syntaxDefaults() {
        ScriptSyntax syntax = ScriptSyntax.defaults();
        assertEquals("#", syntax.comment);
        assertEquals("parallel", syntax.parallelKeyword);
        assertEquals("repeat", syntax.repeatKeyword);
        assertEquals("wait", syntax.waitKeyword);
        assertEquals("{", syntax.blockOpen);
        assertEquals("}", syntax.blockClose);
    }

    @Test
    void parseFile() throws Exception {
        File file = File.createTempFile("cmd2-script", ".txt");
        try {
            FileWriter writer = new FileWriter(file);
            writer.write("step\nrepeat 2 {\nshoot\n}\n");
            writer.close();
            run(TextScript.parseFile(verbs, file), 6);
            assertEquals(3, ran.get());
            run(TextScript.parseFile(verbs, ScriptSyntax.defaults(), file), 6);
            assertEquals(6, ran.get());
        } finally {
            file.delete();
        }
    }

    @Test
    void verbRegistryBasics() {
        assertTrue(verbs.has("step"));
        assertFalse(verbs.has("nope"));
        assertTrue(verbs.verbs().contains("step"));
        assertThrows(UnsupportedOperationException.class,
                () -> verbs.verbs().add("x"));
        Command command = verbs.create("step", "a");
        assertEquals(Collections.singletonList("a"), seenArgs);
        assertThrows(IllegalArgumentException.class, () -> verbs.create("nope"));
        // Chaining returns the registry.
        VerbRegistry registry = new VerbRegistry();
        assertEquals(registry, registry.register("x", args -> Streams.none()));
    }

    @Test
    void autoScriptBuilder() {
        AtomicInteger count = new AtomicInteger();
        Stream<Boolean> script = AutoScript.script(s -> s
                .runOnce(count::incrementAndGet)
                .parallel(p -> p.runOnce(count::incrementAndGet))
                .race(r -> r.runOnce(count::incrementAndGet))
                .waitMs(0)
                .waitUntil(() -> true)
                .repeatTimes(2, r -> r.runOnce(count::incrementAndGet))
                .verb(verbs, "step"));
        run(script, 12);
        assertEquals(5, count.get());
        assertEquals(1, ran.get());
    }

    @Test
    void autoScriptDeadlineEitherTimeoutRepeatUntil() {
        AtomicInteger count = new AtomicInteger();
        Stream<Boolean> deadline = AutoScript.script(s -> s
                .deadline(Streams.runOnce(count::incrementAndGet),
                        p -> p.step(Streams.idle())));
        run(deadline, 3);
        assertEquals(CommandLifecycle.FINISHED, scheduler.getLifecycle(deadline));

        Stream<Boolean> either = AutoScript.script(s -> s.either(
                () -> true,
                t -> t.runOnce(count::incrementAndGet),
                f -> f.runOnce(() -> count.addAndGet(100))));
        run(either, 4);
        assertEquals(2, count.get());

        Stream<Boolean> timeout = AutoScript.script(s -> s
                .timeout(0, t -> t.step(Streams.idle())));
        run(timeout, 3);
        assertEquals(CommandLifecycle.FINISHED, scheduler.getLifecycle(timeout));

        AtomicInteger cycles = new AtomicInteger();
        Stream<Boolean> repeatUntil = AutoScript.script(s -> s.repeatUntil(
                () -> cycles.get() >= 2,
                r -> r.runOnce(cycles::incrementAndGet)));
        run(repeatUntil, 10);
        assertTrue(cycles.get() >= 2);
        assertEquals(CommandLifecycle.FINISHED, scheduler.getLifecycle(repeatUntil));
    }

    @Test
    void autoScriptEmptyBuildFinishes() {
        Stream<Boolean> script = new AutoScript().build();
        run(script, 1);
        assertEquals(CommandLifecycle.FINISHED, scheduler.getLifecycle(script));
        AutoScript builder = new AutoScript();
        assertEquals(builder, builder.step(Streams.none()));
    }

    @Test
    void scriptEditorHtml() {
        String html = ScriptEditor.html(verbs, "step <here> & there");
        assertTrue(html.contains("\"shoot\""));
        assertTrue(html.contains("\"step\""));
        assertTrue(html.contains("step &lt;here&gt; &amp; there"));
        assertTrue(html.contains("trailing tokens after"));
        assertTrue(html.contains("needs a block-open"));
        assertTrue(html.contains("non-negative"));

        ScriptSyntax syntax = ScriptSyntax.builder()
                .parallelKeyword("together").build();
        String custom = ScriptEditor.html(verbs, syntax, null);
        assertTrue(custom.contains("together"));
    }
    @Test
    void multilineComments() {
        String script = "'''\ncollect flower\nshoot\n'''\nshoot\n"
                + "wait 5 ''' inline ''' \n# ''' not a block\nshoot";
        assertEquals(Collections.emptyList(), TextScript.check(verbs, script));
        assertFalse(TextScript.check(verbs, "''' never closed\nshoot").isEmpty());
        assertTrue(TextScript.check(verbs, "''' never closed\nshoot")
                .get(0).contains("unclosed multiline comment"));
    }
}
