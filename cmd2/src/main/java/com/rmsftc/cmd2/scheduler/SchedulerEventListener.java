package com.rmsftc.cmd2.scheduler;

import com.rmsftc.cmd2.command.Command;

//todo should probably make all of the functions default to nothing
public interface SchedulerEventListener {
    void onScheduled(Command command);
    void onFinished(Command command);
    void onInterrupted(Command command);
    void onCancelled(Command command);
}
