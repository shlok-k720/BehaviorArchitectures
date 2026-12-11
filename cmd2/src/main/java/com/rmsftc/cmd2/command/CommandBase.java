package com.rmsftc.cmd2.command;

public abstract class CommandBase implements Command {
    protected final String name;


    public CommandBase(String name) {
        this.name = name;
    }

    @Override
    public String getName() {
        return name;
    }




}
