package com.rmsftc.ftc;

/**
 * Opt-in crash capture: delegates to FTCUtils' crash capture (a
 * chained uncaught-exception handler that logs the stack trace and
 * the log ring buffer's last lines, flushes sinks, then delegates to
 * the previous handler — the crash still crashes, it is just
 * recorded first), and additionally raises {@link BAFault#CRASH} in
 * the {@link Faults} registry so the fault line shows it.
 *
 * <p>Off by default (quiet defaults): nothing installs this for you.
 * Opt in with {@code manager.installCrashCapture()} or
 * {@code manager.enableLogging(telemetry, true, BAType.CMD2)} in
 * {@code build()}. Installing twice is a no-op; {@link #uninstall()}
 * restores the previous handler, but only if capture is still the
 * installed handler (someone else's later handler is left alone).
 *
 * <p>Chain order on a crash: FTCUtils logs/flushes first, then this
 * class raises the fault, then the handler that was installed
 * before capture runs.
 */
public final class CrashCapture {

    private static Thread.UncaughtExceptionHandler previous;
    private static Thread.UncaughtExceptionHandler installed;

    private CrashCapture() {
    }

    /** Installs capture (idempotent). Returns true if now installed. */
    public static synchronized boolean install() {
        if (installed != null) {
            // Already ours; make sure the FTCUtils half is on too.
            com.rmsftc.utils.logger.CrashCapture.install();
            return isInstalled();
        }
        previous = Thread.getDefaultUncaughtExceptionHandler();
        installed = new Thread.UncaughtExceptionHandler() {
            @Override
            public void uncaughtException(Thread thread, Throwable error) {
                handle(thread, error);
            }
        };
        Thread.setDefaultUncaughtExceptionHandler(installed);
        // FTCUtils capture chains to our handler, so its log/flush
        // runs first and the fault raise second.
        com.rmsftc.utils.logger.CrashCapture.install();
        return isInstalled();
    }

    /**
     * Removes capture, restoring the handler installed before
     * {@link #install()} if capture is still the default. Returns
     * true if capture is no longer installed by us.
     */
    public static synchronized boolean uninstall() {
        if (installed == null) {
            return com.rmsftc.utils.logger.CrashCapture.uninstall()
                    || !com.rmsftc.utils.logger.CrashCapture.isInstalled();
        }
        com.rmsftc.utils.logger.CrashCapture.uninstall();
        boolean restored = true;
        if (Thread.getDefaultUncaughtExceptionHandler() == installed) {
            Thread.setDefaultUncaughtExceptionHandler(previous);
        } else {
            // Someone replaced us; leave their handler alone.
            restored = false;
        }
        installed = null;
        previous = null;
        return restored;
    }

    /** Whether crash capture is currently installed. */
    public static synchronized boolean isInstalled() {
        return installed != null
                && com.rmsftc.utils.logger.CrashCapture.isInstalled();
    }

    /**
     * Records one crash as a fault, then chains to the previous
     * handler. Split out (package-private) so tests can drive it
     * without crashing the JVM. Recording never throws: a failure
     * here must not mask the original crash, and chaining always
     * happens. The crash log line itself is FTCUtils' half of the
     * chain.
     */
    static void handle(Thread thread, Throwable error) {
        Thread.UncaughtExceptionHandler chain;
        synchronized (CrashCapture.class) {
            chain = previous;
        }
        try {
            String where = thread == null ? "unknown thread"
                    : "thread " + thread.getName();
            Faults.raise(BAFault.CRASH, where + ": " + error);
        } catch (RuntimeException ignored) {
            // Recording must never mask the crash itself.
        }
        if (chain != null) {
            chain.uncaughtException(thread, error);
        } else if (error != null) {
            // No previous handler: keep the platform's visible trace.
            error.printStackTrace();
        }
    }
}
