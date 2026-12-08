package com.rmsftc.cmd2.coroutine

//enum class CoroutineState {
//    RUNNING,
//    YIELDING,
//    FINISHED,
//    IDLE
//}

interface CoroutineState {
    fun isRunning(): Boolean
}