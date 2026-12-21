package com.rmsftc.ftc

import android.util.Log
import com.rmsftc.cmd1.cmd.InstantCommand

/**
 * Writes [message] to the Android log (logcat) once, then finishes
 * immediately (SolversLib's `LogCatCommand`). Read it in Android Studio's
 * Logcat window or with `adb logcat`, filtered by [tag]. Unlike
 * `PrintCommand`, which writes to standard output, this goes through
 * Android's logging system, so it is visible while the robot is running
 * and can be filtered by tag and priority.
 *
 * It runs even while the OpMode is disabled, so it can log during init.
 * The default tag and priority are this library's choice (SolversLib's
 * defaults were not verified): tag `"BehaviorArchitectures"`, priority
 * [Log.INFO]. Pass a priority from [Log] (`Log.DEBUG`, `Log.WARN`,
 * `Log.ERROR`, ...) to change it.
 */
class LogCatCommand(
    private val tag: String,
    private val message: String,
    priority: Int
) : InstantCommand() {
    // Not named `priority`: CommandBase already has a scheduling priority.
    private val logPriority: Int = priority

    /** Logs [message] with the default tag and priority. */
    constructor(message: String) : this(DEFAULT_TAG, message, Log.INFO)

    /** Logs [message] with the default tag at [priority]. */
    constructor(message: String, priority: Int) : this(DEFAULT_TAG, message, priority)

    /** Logs [message] under [tag] at the default priority. */
    constructor(tag: String, message: String) : this(tag, message, Log.INFO)

    init {
        require(tag.isNotBlank()) { "LogCatCommand tag must not be blank" }
        require(message.isNotBlank()) { "LogCatCommand message must not be blank" }
        runsWhenDisabled = true
    }

    override fun start() {
        Log.println(logPriority, tag, message)
    }

    companion object {
        /** The tag used when none is given. */
        const val DEFAULT_TAG = "BehaviorArchitectures"
    }
}
