package com.rmsftc.cmd2.coroutine

import com.rmsftc.cmd2.token.Token
import kotlin.coroutines.Continuation
import kotlin.coroutines.resumeWithException

class CoroutineJob internal constructor(
    val name: String,
    val requirements: Set<Token>
) {
    var isActive: Boolean = true
        private set
    internal var continuation: Continuation<Unit>? = null

    /** Cancels the coroutine; on the next resume it throws CoroutineCanceledException to trigger try/finally */
    fun cancel() {
        if (!isActive) return
        isActive = false
        val cont = continuation
        continuation = null
        // Resume immediately with an exception so any try/finally block runs right away!
        cont?.resumeWithException(CoroutineCanceledException())
    }
}