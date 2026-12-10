package com.rmsftc.cmd2.priority;

public class Priority {
    private final int value;

     public Priority(int value) {
         this.value = value;
     }

    public int getValue() {
        return value;
    }

    //conflict methods here

    public static Priority defaultPriority() {
        return new Priority(0);
    }

    public int compareTo(Priority priority) {
        return 0;
    }
}
