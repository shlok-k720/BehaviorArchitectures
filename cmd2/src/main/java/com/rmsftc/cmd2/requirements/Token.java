package com.rmsftc.cmd2.requirements;

public interface Token {
    String getName();

    static Token of(String name) {
        return () -> name;
    }


}
