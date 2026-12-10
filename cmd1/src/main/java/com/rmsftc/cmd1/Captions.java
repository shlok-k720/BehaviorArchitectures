package com.rmsftc.cmd1;

/**
 * Log captions for command lifecycle events, passed as the caption to
 * {@code com.rmsftc.utils.logger.Logger.log(caption, data)}. Attach a
 * {@code LogSystem} to receive them.
 */
public final class Captions {
    private Captions() {}

    public static final String CMD_SCHEDULED = "com.rmsftc.cmd1: Command Scheduled";
    public static final String CMD_FINISHED = "com.rmsftc.cmd1: Command Finished";
    public static final String CMD_CANCELLED = "com.rmsftc.cmd1: Command Cancelled";
    public static final String CMD_INTERRUPTED = "com.rmsftc.cmd1: Command Interrupted";
    public static final String CMD_SUSPENDED = "com.rmsftc.cmd1: Command Suspended";
    public static final String CMD_RESUMED = "com.rmsftc.cmd1: Command Resumed";
    public static final String CMD_PRINT = "com.rmsftc.cmd1: PrintCommand";
}
