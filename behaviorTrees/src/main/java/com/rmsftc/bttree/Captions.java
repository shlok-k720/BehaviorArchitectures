package com.rmsftc.bttree;

/**
 * Log captions for behavior-tree lifecycle events, passed as the caption
 * to {@code com.rmsftc.bttree.logging.Log}. By default those events
 * forward to FTCUtils' {@code Logger}; attach a {@code LogSystem} there
 * to receive them, or set a typed sink on {@code Log} instead. All of
 * these are INFO. Nothing is logged per tick: a running node logs once
 * when it starts and once when it finishes, however many ticks it takes.
 */
public final class Captions {
    private Captions() {}

    public static final String NODE_STARTED = "com.rmsftc.bttree: Node Started";
    /**
     * No longer emitted: logging every tick of every node flooded
     * telemetry. Kept so existing references still compile; filter on
     * {@link #NODE_STARTED} / {@link #NODE_FINISHED} instead.
     */
    public static final String NODE_TICKED = "com.rmsftc.bttree: Node Ticked";
    public static final String NODE_FINISHED = "com.rmsftc.bttree: Node Finished";
    public static final String NODE_INVALIDATED = "com.rmsftc.bttree: Node Invalidated";
    public static final String NODE_RESET = "com.rmsftc.bttree: Node Reset";
}
