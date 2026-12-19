package com.rmsftc.fsm;

/**
 * Log captions for state-machine lifecycle events, passed as the caption
 * to FTCUtils' {@code Logger} under {@code com.rmsftc.fsm.logging.LogType}.
 * Attach a {@code LogSystem} (or {@code Logger.attachSink(...)}) there to
 * receive them; INFO only flows after the type is opted in. Lifecycle
 * events are INFO, {@link #FSM_START_IGNORED} is WARN, {@link #FSM_ERROR}
 * is ERROR.
 */
public final class Captions {
    private Captions() {}

    public static final String FSM_STATE_ENTERED = "com.rmsftc.fsm: State Entered";
    public static final String FSM_STATE_EXITED = "com.rmsftc.fsm: State Exited";
    public static final String FSM_FINISHED = "com.rmsftc.fsm: Finished";
    public static final String FSM_STOPPED = "com.rmsftc.fsm: Stopped";
    public static final String FSM_START_IGNORED = "com.rmsftc.fsm: Start Ignored";
    public static final String FSM_PRINT = "com.rmsftc.fsm: PrintCase";
    public static final String FSM_ERROR = "com.rmsftc.fsm: Error";
}
