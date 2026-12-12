package com.rmsftc.cmd2.priority;

/**
 * How important a command is when it conflicts with a running command.
 * Bigger value wins: a command blocked by a higher-priority holder follows
 * its BlockedBehavior instead of overriding. Default is 0.
 */
public class Priority {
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

    public int compareTo(Priority other) {
        return Integer.compare(this.value, other.value);
    }
}
