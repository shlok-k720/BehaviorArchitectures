package com.rmsftc.cmd2.command;

import com.rmsftc.cmd2.behavior.EndCondition;

public interface Command {
    String getName();
    void initialize();
    void execute();

    boolean done();

    void end(EndCondition endCondition);
}
