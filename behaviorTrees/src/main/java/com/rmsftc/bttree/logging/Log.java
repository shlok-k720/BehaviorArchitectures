package com.rmsftc.bttree.logging;

import java.util.EnumSet;
import java.util.Set;
import java.util.function.BiConsumer;
import com.rmsftc.utils.logger.Logger;

/**
 * Logging hook for the behaviorTrees module. Every event carries a typed
 * {@link LogType} (which part of the library it came from) and a
 * {@link LogLevel} (how important it is), so a sink can filter by either
 * instead of parsing caption strings.
 *
 * <p>By default events forward to FTCUtils' {@code Logger} with their
 * level, so attaching a {@code LogSystem} there receives them — no wiring
 * needed. On a robot, {@code manager.enableLogging(telemetry)} also
 * writes them to telemetry, quiet by default (warnings and errors only);
 * pass the ftc module's {@code BAType.TREES} there to opt this
 * module's info events
 * in. {@link #setTypedSink} replaces the Logger forwarding entirely.
 *
 * <p>Filtering: {@link #setEnabledTypes} chooses which types' DEBUG/INFO
 * events pass; WARN and ERROR always pass, whatever is enabled, so a
 * quiet configuration never hides a problem. By default every type is
 * enabled. Lifecycle events are logged at INFO, rejections and dropped
 * work at WARN, failures at ERROR; nothing here logs per tick.
 *
 * <p>A sink that throws never breaks the caller: sink failures are
 * swallowed, because logging must not take the robot down with it.
 */
public final class Log {

    /** Receives log events with their type and level. */
    public interface Sink {
        void log(LogType type, LogLevel level, String caption, String message);
    }

    /** Default sink: forwards to FTCUtils' Logger. */
    private static final Sink LOGGER_SINK =
            (type, level, caption, message) -> Logger.log(
                    com.rmsftc.utils.logger.LogLevel.valueOf(
                            level.name()), caption, message);

    private static volatile Sink sink = LOGGER_SINK;
    private static volatile Set<LogType> enabledTypes =
            EnumSet.allOf(LogType.class);

    private Log() {
    }

    /**
     * Sets the sink events go to, replacing the default. Pass null to
     * restore the default (forwarding to FTCUtils' Logger).
     */
    public static void setTypedSink(Sink sink) {
        Log.sink = sink != null ? sink : LOGGER_SINK;
    }

    /**
     * Legacy untyped sink: receives every event that passes the filter
     * as (caption, message), without type or level — the same shape
     * the standalone modules' {@code Log.setSink} has, so code moving
     * between modules sees one API. Prefer {@link #setTypedSink}.
     * Pass null to restore the default (forwarding to FTCUtils'
     * Logger).
     */
    public static void setSink(BiConsumer<String, String> sink) {
        Log.sink = sink == null ? LOGGER_SINK
                : (type, level, caption, message) ->
                        sink.accept(caption, message);
    }

    /**
     * Chooses which types' DEBUG/INFO events pass. WARN and ERROR always
     * pass. {@code setEnabledTypes()} with no types is the quiet setting:
     * warnings and errors only.
     */
    public static void setEnabledTypes(LogType... types) {
        EnumSet<LogType> enabled = EnumSet.noneOf(LogType.class);
        if (types != null) {
            for (LogType type : types) {
                if (type != null) {
                    enabled.add(type);
                }
            }
        }
        enabledTypes = enabled;
    }

    /** The types whose DEBUG/INFO events currently pass (a copy). */
    public static Set<LogType> enabledTypes() {
        return EnumSet.copyOf(enabledTypes);
    }

    /** Whether an event of this type and level would pass the filter. */
    public static boolean isEnabled(LogType type, LogLevel level) {
        return level == LogLevel.WARN || level == LogLevel.ERROR
                || enabledTypes.contains(type);
    }

    public static void log(LogType type, LogLevel level,
                           String caption, String message) {
        Sink current = sink;
        if (current == null || !isEnabled(type, level)) {
            return;
        }
        try {
            current.log(type, level, caption, message);
        } catch (RuntimeException ignored) {
            // One broken sink must not break the caller.
        }
    }

    public static void log(LogLevel level, String caption, String message) {
        log(LogType.TREES, level, caption, message);
    }

    /** INFO event under this module's own type. */
    public static void log(String caption, String message) {
        log(LogLevel.INFO, caption, message);
    }

    public static void debug(String caption, String message) {
        log(LogLevel.DEBUG, caption, message);
    }

    public static void info(String caption, String message) {
        log(LogLevel.INFO, caption, message);
    }

    public static void warn(String caption, String message) {
        log(LogLevel.WARN, caption, message);
    }

    public static void error(String caption, String message) {
        log(LogLevel.ERROR, caption, message);
    }

    public static void debug(LogType type, String caption, String message) {
        log(type, LogLevel.DEBUG, caption, message);
    }

    public static void info(LogType type, String caption, String message) {
        log(type, LogLevel.INFO, caption, message);
    }

    public static void warn(LogType type, String caption, String message) {
        log(type, LogLevel.WARN, caption, message);
    }

    public static void error(LogType type, String caption, String message) {
        log(type, LogLevel.ERROR, caption, message);
    }
}
