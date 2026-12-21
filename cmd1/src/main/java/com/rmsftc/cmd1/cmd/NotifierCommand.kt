package com.rmsftc.cmd1.cmd

import com.rmsftc.utils.logger.Logger
import com.rmsftc.cmd1.logging.LogType
import com.rmsftc.cmd1.Captions
import com.rmsftc.cmd1.EndCondition

/**
 * Runs [toRun] over and over on its own background thread, once every
 * [periodMs] milliseconds, until this command is cancelled (WPILib v2's /
 * SolversLib's `NotifierCommand`). It never finishes on its own. The first
 * run happens as soon as the command starts.
 *
 * WARNING: [toRun] runs off the OpMode/scheduler thread, at the same time
 * as your loop code. Anything it touches (hardware included) must be safe
 * to use from two threads at once, and it must not block for long:
 * [end] interrupts the thread and waits briefly for it to stop.
 */
class NotifierCommand(
    private val toRun: Runnable,
    private val periodMs: Long,
    vararg tokens: Any
) : CommandImpl() {
    @Volatile
    private var stopped = true

    // A failing run is logged once per failure streak, not every period:
    // the first failure is the signal, repeats are spam. A successful
    // run re-arms the log.
    @Volatile
    private var failureLogged = false
    private var thread: Thread? = null

    init {
        require(periodMs > 0) { "periodMs must be > 0, was $periodMs" }
        addRequirements(*tokens)
    }

    override fun start() {
        startThread()
    }

    private fun startThread() {
        stopped = false
        val worker = Thread({
            while (!stopped) {
                try {
                    toRun.run()
                    failureLogged = false
                } catch (e: Exception) {
                    // Keep notifying even if one run fails.
                    if (!failureLogged) {
                        failureLogged = true
                        Logger.error(LogType.CMD1, 
                            Captions.CMD_ERROR,
                            "name=$name,error=$e"
                        )
                    }
                }
                try {
                    Thread.sleep(periodMs)
                } catch (e: InterruptedException) {
                    break
                }
            }
        }, "NotifierCommand")
        worker.isDaemon = true
        thread = worker
        worker.start()
    }

    override fun loop() {
        // Resuming from suspension does not re-run start(), so restart the
        // thread here if end(SUSPENDED) stopped it.
        if (thread == null) {
            startThread()
        }
    }

    override fun isRunning(): Boolean = true

    override fun end(endCondition: EndCondition) {
        stopped = true
        val worker = thread
        thread = null
        if (worker != null) {
            worker.interrupt()
            try {
                // Wait briefly so no run is still in flight after end().
                worker.join(STOP_WAIT_MS)
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
            }
        }
    }

    private companion object {
        const val STOP_WAIT_MS = 500L
    }
}
