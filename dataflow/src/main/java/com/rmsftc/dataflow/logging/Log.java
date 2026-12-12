package com.rmsftc.dataflow.logging;

import java.util.function.BiConsumer;

/**
 * Logging hook for this module. Nothing is logged until a sink is set:
 *
 * <pre>
 * Log.setSink((caption, message) -&gt; telemetry.addData(caption, message));
 * </pre>
 */
public final class Log {
    private static BiConsumer<String, String> sink;

    private Log() {
    }

    public static void setSink(BiConsumer<String, String> sink) {
        Log.sink = sink;
    }

    public static void log(String caption, String message) {
        if (sink != null) {
            sink.accept(caption, message);
        }
    }
}
