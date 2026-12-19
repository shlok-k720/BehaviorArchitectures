package com.rmsftc.cmd1;

/**
 * Log captions for command lifecycle events, passed as the caption to
 * FTCUtils' {@code Logger} under this module's {@code logging.LogType}.
 * Attach a {@code LogSystem} (or {@code Logger.attachSink(...)}) there
 * to receive them; INFO only flows after the type is opted in. Lifecycle events are
 * INFO, {@link #CMD_REJECTED} is WARN, {@link #CMD_ERROR} is ERROR.
 */
public final class Captions {
    private Captions() {}

    public static final String CMD_SCHEDULED = "com.rmsftc.cmd1: Command Scheduled";
    public static final String CMD_QUEUED = "com.rmsftc.cmd1: Command Queued";
    public static final String CMD_REJECTED = "com.rmsftc.cmd1: Command Rejected";
    public static final String CMD_FINISHED = "com.rmsftc.cmd1: Command Finished";
    public static final String CMD_CANCELLED = "com.rmsftc.cmd1: Command Cancelled";
    public static final String CMD_INTERRUPTED = "com.rmsftc.cmd1: Command Interrupted";
    public static final String CMD_SUSPENDED = "com.rmsftc.cmd1: Command Suspended";
    public static final String CMD_RESUMED = "com.rmsftc.cmd1: Command Resumed";
    public static final String CMD_PRINT = "com.rmsftc.cmd1: PrintCommand";
    public static final String CMD_ERROR = "com.rmsftc.cmd1: Command Error";
}
