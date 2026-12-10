package com.rmsftc.cmd2.requirements;

public interface Token {
    String getName();

    static Token of(String name) {
        return () -> name;
    }

    default boolean sameAs(Token other) {
        return this.getName().equals(other.getName());
    }
}
