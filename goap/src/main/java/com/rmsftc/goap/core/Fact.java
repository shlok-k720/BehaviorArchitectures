package com.rmsftc.goap.core;

import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

/**
 * A typed world-state fact. A fact is identified by the object itself —
 * define facts next to the code that cares about them, and the compiler
 * checks every use.
 *
 * <pre>
 * public static final Fact&lt;Boolean&gt; HAS_POLLEN = Fact.flag("hasPollen");
 * public static final Fact&lt;Integer&gt; BALLS_HELD = Fact.integer("ballsHeld", 0);
 * public static final Fact&lt;Double&gt; DISTANCE = Fact.number("distance", 0.0);
 * </pre>
 *
 * <p><b>Named facts are interned by name:</b> {@code Fact.flag("hasPollen")}
 * always returns the same object, so {@code flag("x") == flag("x")} and
 * two files that both ask for {@code "hasPollen"} are talking about the
 * same fact. That is the point of naming one — but it also means a name
 * is a shared label: asking for the same name with a different type or
 * default value throws, naming both, instead of silently splitting the
 * world in two. Names are trimmed; blank names are rejected.
 *
 * <p>Unnamed facts ({@link #of}) keep the original identity semantics:
 * every call is a new, distinct fact, even with the same default. Use
 * them when a fact is private to one class; use a named fact when
 * several places must agree on it or when you want readable
 * {@link WorldState} printing ({@code {hasPollen=true}}).
 */
public final class Fact<T> {
    /** Named facts by (trimmed) name. Interning is what makes == work. */
    private static final Map<String, Fact<?>> NAMED = new ConcurrentHashMap<>();

    private final String name;
    private final T defaultValue;

    private Fact(String name, T defaultValue) {
        this.name = name;
        this.defaultValue = defaultValue;
    }

    /**
     * A new unnamed fact with the given default. Every call is a
     * distinct fact. The default must not be null (a null default is
     * indistinguishable from "never set").
     */
    public static <T> Fact<T> of(T defaultValue) {
        if (defaultValue == null) {
            throw new IllegalArgumentException(
                    "fact default value must not be null; pick a real default "
                            + "like false, 0, or an enum constant");
        }
        return new Fact<>(null, defaultValue);
    }

    /**
     * The named boolean fact {@code name}, defaulting to false.
     * Interned: the same name always returns the same fact.
     */
    public static Fact<Boolean> flag(String name) {
        return named(name, Boolean.FALSE);
    }

    /**
     * The named boolean fact {@code name} with the given default.
     * Interned; re-asking with a different default throws.
     */
    public static Fact<Boolean> flag(String name, boolean defaultValue) {
        return named(name, defaultValue);
    }

    /** The named integer fact {@code name}. Interned; see {@link #flag}. */
    public static Fact<Integer> integer(String name, int defaultValue) {
        return named(name, defaultValue);
    }

    /** The named double fact {@code name}. Interned; see {@link #flag}. */
    public static Fact<Double> number(String name, double defaultValue) {
        if (Double.isNaN(defaultValue)) {
            throw new IllegalArgumentException(
                    "fact '" + name + "' default must not be NaN; "
                            + "NaN never equals itself, so goals on it could never be satisfied");
        }
        return named(name, defaultValue);
    }

    /**
     * The named fact {@code name} of any type (an enum, a String, ...).
     * Interned by name: a second call with the same name returns the
     * same fact if the default matches, and throws if it does not
     * (different default value or different type).
     */
    @SuppressWarnings("unchecked")
    public static <T> Fact<T> named(String name, T defaultValue) {
        String key = checkName(name);
        if (defaultValue == null) {
            throw new IllegalArgumentException(
                    "fact '" + key + "' default value must not be null; "
                            + "pick a real default like false, 0, or an enum constant");
        }
        Fact<?> existing = NAMED.get(key);
        if (existing != null) {
            checkCompatible(key, existing, defaultValue);
            return (Fact<T>) existing;
        }
        Fact<T> created = new Fact<>(key, defaultValue);
        Fact<?> raced = NAMED.putIfAbsent(key, created);
        if (raced != null) {
            checkCompatible(key, raced, defaultValue);
            return (Fact<T>) raced;
        }
        return created;
    }

    private static void checkCompatible(String name, Fact<?> existing, Object defaultValue) {
        if (!existing.defaultValue.getClass().equals(defaultValue.getClass())) {
            throw new IllegalArgumentException(
                    "fact '" + name + "' already exists as a "
                            + existing.defaultValue.getClass().getSimpleName()
                            + " fact (default " + existing.defaultValue
                            + "); cannot also be a "
                            + defaultValue.getClass().getSimpleName()
                            + " fact — pick one type, or rename one of them");
        }
        if (!Objects.equals(existing.defaultValue, defaultValue)) {
            throw new IllegalArgumentException(
                    "fact '" + name + "' already exists with default "
                            + existing.defaultValue + "; cannot redeclare it with default "
                            + defaultValue + " — use the same default everywhere, "
                            + "or rename one of them");
        }
    }

    private static String checkName(String name) {
        if (name == null || name.trim().isEmpty()) {
            throw new IllegalArgumentException(
                    "fact name must not be null or blank, was "
                            + (name == null ? "null" : "'" + name + "'")
                            + "; pass a short label like \"hasPollen\"");
        }
        return name.trim();
    }

    /** The fact's name, or null for an unnamed {@link #of} fact. */
    public String getName() {
        return name;
    }

    /** True if this fact was created with a name (and is interned). */
    public boolean isNamed() {
        return name != null;
    }

    public T getDefaultValue() {
        return defaultValue;
    }

    /**
     * The name for named facts ({@code hasPollen}); unnamed facts print
     * as {@code fact#<id>} since they have no label — name a fact if
     * you want readable state printing.
     */
    @Override
    public String toString() {
        return name != null
                ? name
                : "fact#" + Integer.toHexString(System.identityHashCode(this));
    }
}
