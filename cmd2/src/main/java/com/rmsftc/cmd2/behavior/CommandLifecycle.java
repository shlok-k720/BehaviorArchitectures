package com.rmsftc.cmd2.behavior;

public enum CommandLifecycle {
    RUNNING,
    ENDED_NATURALLY,
    CONFLICTED,
    ENDED_INTERRUPTED,
    SCHEDULED
    //todo add more here
}
