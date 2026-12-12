package com.rmsftc.cmd2.requirements;

import java.util.function.Supplier;

public abstract class Token implements Supplier<String> {
    public abstract String getName();

    @Override
    public final String get() {
        return getName();
    }

    public static Token of(String name) {
        return new Token() {
            @Override
            public String getName() {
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
