package com.rmsftc.cmd2.requirements;

import com.rmsftc.cmd2.validation.Validate;

import java.util.function.Supplier;

public abstract class Token implements Supplier<String> {
    public abstract String getName();

    @Override
    public final String get() {
        return getName();
    }

    public static Token of(String name) {
        String checked = Validate.name(name, "Token.of name");
        return new Token() {
            @Override
            public String getName() {
                return checked;
            }
        };
    }

    @Override
    public String toString() {
        return "Token(" + getName() + ")";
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
