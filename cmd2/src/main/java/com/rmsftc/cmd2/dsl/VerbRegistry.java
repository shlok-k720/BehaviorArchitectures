package com.rmsftc.cmd2.dsl;

import com.rmsftc.cmd2.command.Command;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/**
 * Named verbs for the text DSL: each verb turns its arguments into a
 * command/stream. Register your robot's actions once, then autos are
 * plain text that can be edited in the pit without recompiling.
 *
 * <pre>
 * VerbRegistry verbs = new VerbRegistry()
 *         .register("collect", args -&gt; intake.collect(args[0]))
 *         .register("shoot", args -&gt; shooter.shootAll())
 *         .register("park", args -&gt; drive.park(args[0]));
 * Stream&lt;Boolean&gt; auto = TextScript.parse(verbs, scriptText);
 * </pre>
 */
public final class VerbRegistry {
    private final Map<String, Function<String[], Command>> verbs = new HashMap<>();

    public VerbRegistry register(String verb, Function<String[], Command> factory) {
        verbs.put(verb, factory);
        return this;
    }

    /** All registered verb names, for editors/checkers. */
    public Set<String> verbs() {
        return Collections.unmodifiableSet(verbs.keySet());
    }

    public boolean has(String verb) {
        return verbs.containsKey(verb);
    }

    public Command create(String verb, String... args) {
        Function<String[], Command> factory = verbs.get(verb);
        if (factory == null) {
            throw new IllegalArgumentException("Unknown verb: " + verb
                    + " (registered: " + verbs.keySet() + ")");
        }
        return factory.apply(args);
    }
}
