package com.rmsftc.cmd2.tokens;

public interface Mechanism extends Token {

    /** Stop all commands that require this mechanism. */
    @Override
    void stopAll();

    
}
