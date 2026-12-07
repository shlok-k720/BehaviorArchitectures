package com.rmsftc.cmd2.coroutine;


public class Coroutine {//TODO
    //this class to be passed as arguments in abstract CoroutineCommand
    //then some builders in mechanism

    public enum Rule {
        //loop another iteration when yield
        // finish
        // other stuff
    }

    private Rule rule;

    public Rule rule() {
        return rule;
    }

    public Coroutine() {

    }


    public void yield() {

    }


    boolean isStillRunning() {
        return false;
    }


}
