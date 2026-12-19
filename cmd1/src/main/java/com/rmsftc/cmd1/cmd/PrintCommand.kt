package com.rmsftc.cmd1.cmd

import com.rmsftc.utils.logger.Logger
import com.rmsftc.cmd1.logging.LogType
import com.rmsftc.cmd1.Captions


/** Prints [message] to standard output once, then finishes. */
class PrintCommand(private val message: String) :
    InstantCommand(Runnable {
        println(message)
        Logger.info(LogType.CMD1, Captions.CMD_PRINT, "message=$message")
    })
