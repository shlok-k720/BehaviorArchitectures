package com.rmsftc.cmd2.token

interface Token {
    fun stopAll() {}
    fun isEnabled(): Boolean = true

    fun getName(): String = javaClass.simpleName

}