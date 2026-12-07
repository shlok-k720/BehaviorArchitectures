package com.rmsftc.cmd2.coroutine;


public class Coroutine {
    private Rule rule = Rule.YIELD;

    public Rule rule() {
        return rule;
    }
    public void yield() {
        this.yield(Rule.YIELD);
    }

    public void yield(Rule rule) {
        this.rule = rule;
    }

    public void finish() {
        rule = Rule.FINISHED;
    }

    boolean isStillRunning() {
        return rule.isStillRunning();
    }
}
