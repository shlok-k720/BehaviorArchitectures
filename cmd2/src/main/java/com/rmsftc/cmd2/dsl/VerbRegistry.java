package com.rmsftc.cmd2.dsl;

import com.rmsftc.utils.logger.Logger;
import com.rmsftc.cmd2.command.Command;
import com.rmsftc.cmd2.logging.LogType;
import com.rmsftc.cmd2.validation.Validate;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.function.DoubleFunction;
import java.util.function.Function;
import java.util.function.IntFunction;
import java.util.function.LongFunction;
import java.util.function.Supplier;

/**
 * Named verbs for the text DSL: each verb turns its arguments into a
 * command/stream. Register your robot's actions once, then autos are
 * plain text that can be edited in the pit without recompiling.
 *
 * <p><b>Typed verbs (preferred).</b> Declare the argument type and the
 * registry parses it for you — and, more importantly,
 * {@link TextScript#check} can reject a bad argument before anything
 * runs, with the line number:
 *
 * <pre>
 * VerbRegistry verbs = new VerbRegistry()
 *         .registerInt("spinup", rpm -&gt; shooter.spinUp(rpm))
 *         .registerString("collect", where -&gt; intake.collect(where))
 *         .registerNoArgs("shoot", shooter::shootAll);
 *
 * TextScript.check(verbs, "spinup fast");
 * // ["line 1: verb 'spinup' needs an integer argument, got 'fast';
 * //   use e.g. 'spinup &lt;integer&gt;'"]
 * </pre>
 *
 * The plain {@link #register(String, Function)} form takes the raw
 * argument array and can only be checked for "verb exists" — a bad
 * argument inside it is found when the factory runs. Re-registering a
 * name replaces the old verb.
 */
public final class VerbRegistry {

    /** The declared argument shape of a verb, for checking and editors. */
    public enum ArgType {
        /** Raw argument array; only the verb name is checked. */
        ANY("any arguments"),
        /** Exactly one integer argument, e.g. {@code spinup 2800}. */
        INT("an integer"),
        /** Exactly one long integer argument. */
        LONG("an integer"),
        /** Exactly one decimal argument, e.g. {@code drive 1.5}. */
        DOUBLE("a number"),
        /** Exactly one {@code true}/{@code false} argument. */
        BOOLEAN("true or false"),
        /** Exactly one word argument, e.g. {@code collect partner}. */
        STRING("one word"),
        /** No arguments, e.g. {@code shoot}. */
        NONE("no arguments");

        private final String description;

        ArgType(String description) {
            this.description = description;
        }

        /** Plain-words description, e.g. "an integer". */
        public String description() {
            return description;
        }
    }

    private static final class Verb {
        final ArgType type;
        final Function<String[], Command> factory;

        Verb(ArgType type, Function<String[], Command> factory) {
            this.type = type;
            this.factory = factory;
        }
    }

    private final Map<String, Verb> verbs = new HashMap<>();

    /**
     * Registers a verb taking the raw argument array. Nothing about the
     * arguments can be checked ahead of time; prefer a typed form
     * ({@link #registerInt} and friends) when the verb takes one value.
     */
    public VerbRegistry register(String verb, Function<String[], Command> factory) {
        Validate.name(verb, "VerbRegistry.register verb");
        Validate.notNull(factory, "VerbRegistry.register factory for '" + verb + "'");
        put(verb, new Verb(ArgType.ANY, factory));
        return this;
    }

    /** Registers a verb taking one integer: {@code spinup 2800}. */
    public VerbRegistry registerInt(String verb, IntFunction<Command> factory) {
        Validate.name(verb, "VerbRegistry.registerInt verb");
        Validate.notNull(factory, "VerbRegistry.registerInt factory for '" + verb + "'");
        put(verb, new Verb(ArgType.INT,
                args -> factory.apply(Integer.parseInt(args[0]))));
        return this;
    }

    /** Registers a verb taking one long integer. */
    public VerbRegistry registerLong(String verb, LongFunction<Command> factory) {
        Validate.name(verb, "VerbRegistry.registerLong verb");
        Validate.notNull(factory, "VerbRegistry.registerLong factory for '" + verb + "'");
        put(verb, new Verb(ArgType.LONG,
                args -> factory.apply(Long.parseLong(args[0]))));
        return this;
    }

    /** Registers a verb taking one decimal number: {@code drive 1.5}. */
    public VerbRegistry registerDouble(String verb, DoubleFunction<Command> factory) {
        Validate.name(verb, "VerbRegistry.registerDouble verb");
        Validate.notNull(factory, "VerbRegistry.registerDouble factory for '" + verb + "'");
        put(verb, new Verb(ArgType.DOUBLE,
                args -> factory.apply(Double.parseDouble(args[0]))));
        return this;
    }

    /** Registers a verb taking {@code true} or {@code false}. */
    public VerbRegistry registerBoolean(String verb, Function<Boolean, Command> factory) {
        Validate.name(verb, "VerbRegistry.registerBoolean verb");
        Validate.notNull(factory, "VerbRegistry.registerBoolean factory for '" + verb + "'");
        put(verb, new Verb(ArgType.BOOLEAN,
                args -> factory.apply(Boolean.parseBoolean(args[0]))));
        return this;
    }

    /** Registers a verb taking one word: {@code collect partner}. */
    public VerbRegistry registerString(String verb, Function<String, Command> factory) {
        Validate.name(verb, "VerbRegistry.registerString verb");
        Validate.notNull(factory, "VerbRegistry.registerString factory for '" + verb + "'");
        put(verb, new Verb(ArgType.STRING, args -> factory.apply(args[0])));
        return this;
    }

    /** Registers a verb taking no arguments: {@code shoot}. */
    public VerbRegistry registerNoArgs(String verb, Supplier<Command> factory) {
        Validate.name(verb, "VerbRegistry.registerNoArgs verb");
        Validate.notNull(factory, "VerbRegistry.registerNoArgs factory for '" + verb + "'");
        put(verb, new Verb(ArgType.NONE, args -> factory.get()));
        return this;
    }

    /** Registers, warning if the verb replaces an earlier registration. */
    private void put(String verb, Verb definition) {
        if (verbs.put(verb, definition) != null) {
            Logger.warn(LogType.DSL, "dsl", "verb '" + verb
                    + "' re-registered; the new factory replaces the old one");
        }
    }

    /** All registered verb names, for editors/checkers. */
    public Set<String> verbs() {
        return Collections.unmodifiableSet(verbs.keySet());
    }

    public boolean has(String verb) {
        return verbs.containsKey(verb);
    }

    /** The declared argument type of a verb, or null if unregistered. */
    public ArgType argType(String verb) {
        Verb found = verbs.get(verb);
        return found == null ? null : found.type;
    }

    /**
     * Checks {@code args} against the verb's declared type without
     * building anything. Returns a plain-words problem (no line number;
     * {@link TextScript#check} adds it), or null if the arguments are
     * fine. Unknown verbs are reported too.
     */
    public String validateArgs(String verb, String... args) {
        Verb found = verbs.get(verb);
        if (found == null) {
            return "unknown verb '" + verb + "' (registered: " + verbs.keySet() + ")";
        }
        String[] checked = args == null ? new String[0] : args;
        switch (found.type) {
            case ANY:
                return null;
            case NONE:
                if (checked.length > 0) {
                    return "verb '" + verb + "' takes no arguments, got '"
                            + join(checked) + "'; write just '" + verb + "'";
                }
                return null;
            default:
                break;
        }
        String placeholder = placeholder(found.type);
        if (checked.length == 0) {
            return "verb '" + verb + "' needs " + found.type.description()
                    + " argument, got none; use e.g. '" + verb + " " + placeholder + "'";
        }
        if (checked.length > 1) {
            return "verb '" + verb + "' takes " + found.type.description()
                    + " argument, got " + checked.length + " ('" + join(checked)
                    + "'); use e.g. '" + verb + " " + placeholder + "'";
        }
        String arg = checked[0];
        if (arg == null || !parses(found.type, arg)) {
            return "verb '" + verb + "' needs " + found.type.description()
                    + " argument, got '" + arg + "'; use e.g. '" + verb + " "
                    + placeholder + "'";
        }
        return null;
    }

    private static String placeholder(ArgType type) {
        switch (type) {
            case INT:
            case LONG:
                return "<integer>";
            case DOUBLE:
                return "<number>";
            case BOOLEAN:
                return "<true|false>";
            case STRING:
                return "<word>";
            default:
                return "<arg>";
        }
    }

    private static boolean parses(ArgType type, String arg) {
        try {
            switch (type) {
                case INT:
                    Integer.parseInt(arg);
                    return true;
                case LONG:
                    Long.parseLong(arg);
                    return true;
                case DOUBLE:
                    double value = Double.parseDouble(arg);
                    // "NaN"/"Infinity" parse but are never a real setting.
                    return !Double.isNaN(value) && !Double.isInfinite(value);
                case BOOLEAN:
                    return arg.equalsIgnoreCase("true") || arg.equalsIgnoreCase("false");
                case STRING:
                    return !arg.trim().isEmpty();
                default:
                    return true;
            }
        } catch (NumberFormatException e) {
            return false;
        }
    }

    private static String join(String[] values) {
        StringBuilder joined = new StringBuilder();
        for (String value : values) {
            if (joined.length() > 0) joined.append(' ');
            joined.append(value);
        }
        return joined.toString();
    }

    /**
     * Builds the verb's command. Typed arguments are validated first,
     * so {@code create("spinup", "fast")} fails here with the same
     * message {@link TextScript#check} reports — not inside your
     * factory.
     */
    public Command create(String verb, String... args) {
        Validate.name(verb, "VerbRegistry.create verb");
        String problem = validateArgs(verb, args);
        if (problem != null) {
            throw new IllegalArgumentException(problem);
        }
        Command command = verbs.get(verb).factory.apply(args == null ? new String[0] : args);
        if (command == null) {
            throw new IllegalStateException(
                    "verb '" + verb + "' factory returned null; return a real"
                            + " command from the factory registered for '" + verb + "'");
        }
        return command;
    }
}
