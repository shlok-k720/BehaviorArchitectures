package com.rmsftc.cmd2.requirements;

import java.util.function.Supplier;

public abstract class Token implements Supplier<String> {
    abstract String getName();

    @Override
    public final String get() {
        return getName();
    }

    static Token of(String name) {
        return new Token() {
            @Override
            String getName() {
                return name;
            }
        };
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof Token && getName().equals(((Token) other).getName());
    }

    @Override
    public int hashCode() {
        return getName().hashCode();
    }
}
