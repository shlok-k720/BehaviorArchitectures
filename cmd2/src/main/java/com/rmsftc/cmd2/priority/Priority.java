package com.rmsftc.cmd2.priority;

/**
 * How important a command is when it conflicts with a running command.
 * Bigger value wins: a command blocked by a higher-priority holder follows
 * its BlockedBehavior instead of overriding. Default is 0.
 */
public class Priority implements Comparable<Priority> {
    private final int value;

     public Priority(int value) {
         this.value = value;
     }

    public int getValue() {
        return value;
    }

    public static Priority defaultPriority() {
        return new Priority(0);
    }

    @Override
    public int compareTo(Priority other) {
        if (other == null) {
            throw new IllegalArgumentException(
                    "Priority.compareTo other must not be null;"
                            + " compare against a real Priority, e.g. new Priority(5)");
        }
        return Integer.compare(this.value, other.value);
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof Priority && value == ((Priority) other).value;
    }

    @Override
    public int hashCode() {
        return value;
    }

    @Override
    public String toString() {
        return "Priority(" + value + ")";
    }
}
