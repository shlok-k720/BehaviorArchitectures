package com.rmsftc.cmd1.cmd

import com.rmsftc.cmd1.Captions

import com.rmsftc.cmd1.logging.Log

/** Prints [message] to standard output once, then finishes. */
class PrintCommand(private val message: String) :
    InstantCommand(Runnable {
        println(message)
        Log.info(Captions.CMD_PRINT, "message=$message")
    })
