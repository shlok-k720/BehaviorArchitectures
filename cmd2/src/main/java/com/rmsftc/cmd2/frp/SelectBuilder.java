package com.rmsftc.cmd2.frp;

import com.rmsftc.cmd2.command.Command;
import com.rmsftc.cmd2.requirements.Token;
import com.rmsftc.cmd2.validation.Validate;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Builds a select stream step by step: a selector that produces a key
 * when the command starts, one command per key, and an optional
 * fallback. Use a typed key — an enum is best — not loose strings:
 *
 * <pre>
 * enum Side { LEFT, RIGHT }
 *
 * Stream&lt;Boolean&gt; auto = Streams.selectBuilder(() -&gt; side)
 *         .option(Side.LEFT, collectLeft())
 *         .option(Side.RIGHT, collectRight())
 *         .otherwise(park())
 *         .build();
 * </pre>
 *
 * The selector is read once, when the built stream initializes, so the
 * choice uses match-time state. Every option (and the fallback) is
 * composed into the result and its requirements are snapshot at
 * {@link #build()} — configure options before building. Mistakes are
 * caught eagerly: a duplicate key, a null option, or building with no
 * selector/options throws {@link IllegalArgumentException} naming the
 * problem and the fix, at build time instead of mid-auto.
 */
public class SelectBuilder<K> {
    private Supplier<K> selector;
    private final Map<K, Command> options = new HashMap<>();
    private Command otherwise;
    private String name;
    private final Set<Token> requirements = new HashSet<>();

    public SelectBuilder() {
    }

    public SelectBuilder(Supplier<K> selector) {
        selector(selector);
    }

    /** The key supplier, read once when the built stream initializes. */
    public SelectBuilder<K> selector(Supplier<K> selector) {
        this.selector = Validate.notNull(selector, "SelectBuilder selector");
        return this;
    }

    /** Adds the command to run when the selector produces {@code key}. */
    public SelectBuilder<K> option(K key, Command command) {
        if (key == null) {
            throw new IllegalArgumentException(
                    "SelectBuilder option key must not be null; use a real key"
                            + " (an enum value or a name), and otherwise(...) for"
                            + " the fallback");
        }
        Validate.notNull(command, "SelectBuilder option command for key '" + key + "'");
        if (options.containsKey(key)) {
            throw new IllegalArgumentException(
                    "SelectBuilder already has an option for key '" + key
                            + "'; remove one of the two option(" + key
                            + ", ...) calls — each key runs exactly one command");
        }
        options.put(key, command);
        return this;
    }

    /** Adds several options at once from a map. Same checks as {@link #option}. */
    public SelectBuilder<K> options(Map<K, Command> options) {
        Validate.notNull(options, "SelectBuilder options");
        for (Map.Entry<K, Command> entry : options.entrySet()) {
            option(entry.getKey(), entry.getValue());
        }
        return this;
    }

    /** The fallback command, run when the selector key matches no option. */
    public SelectBuilder<K> otherwise(Command command) {
        this.otherwise = Validate.notNull(command, "SelectBuilder otherwise command");
        return this;
    }

    /** Name for the built stream (default "Select"). */
    public SelectBuilder<K> named(String name) {
        this.name = Validate.name(name, "SelectBuilder named name");
        return this;
    }

    /** Extra tokens the built stream claims, on top of its options'. Accumulates. */
    public SelectBuilder<K> requiring(Token... tokens) {
        for (Token token : Validate.noNulls(tokens, "SelectBuilder requiring tokens")) {
            requirements.add(token);
        }
        return this;
    }

    public Stream<Boolean> build() {
        if (selector == null) {
            throw new IllegalStateException(
                    "SelectBuilder needs a selector: call"
                            + " Streams.selectBuilder(() -> key) or .selector(...)"
                            + " before build()");
        }
        if (options.isEmpty() && otherwise == null) {
            throw new IllegalStateException(
                    "SelectBuilder has nothing to run: add at least one"
                            + " .option(key, command) or an .otherwise(command)"
                            + " before build()");
        }
        Stream<Boolean> stream = new SelectStream<>(selector, options, otherwise);
        if (name != null) {
            stream.withName(name);
        }
        stream.addRequirements(requirements.toArray(new Token[0]));
        return stream;
    }
}
