package com.rmsftc.ftc;

import com.rmsftc.utils.logger.Logger;

/**
 * This module's own logging (manager, converter, OpMode lifecycle),
 * tagged {@link BAType#FTC} so FTCUtils' {@code Logger} type filter
 * governs it like every other module: INFO reaches sinks only when FTC
 * is opted in, WARN and ERROR always pass.
 */
final class FtcLog {
    private FtcLog() {
    }

    static void info(String caption, String message) {
        Logger.info(BAType.FTC, caption, message);
    }

    static void warn(String caption, String message) {
        Logger.warn(BAType.FTC, caption, message);
    }

    static void error(String caption, String message) {
        Logger.error(BAType.FTC, caption, message);
    }
}
