package com.rmsftc.ftc;

import com.rmsftc.cmd2.frp.Stream;
import com.rmsftc.cmd2.frp.Streams;
import com.rmsftc.goap.agent.GoapAgent;

/** Bridges the goap module into cmd2 stream commands. */
public final class GoapCommands {
    private GoapCommands() {
    }

    /** A stream that ticks the agent each loop until its goal is reached. */
    public static Stream<Boolean> runAgent(GoapAgent agent) {
        return Streams.run(agent::tick).until(agent::goalReached);
    }

    /** A stream that ticks the agent forever (replanning as needed). */
    public static Stream<Boolean> tickAgent(GoapAgent agent) {
        return Streams.run(agent::tick);
    }
}
