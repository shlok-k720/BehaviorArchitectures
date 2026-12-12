package com.rmsftc.ftc;

import com.rmsftc.cmd2.command.CommandBase;
import com.rmsftc.cmd2.requirements.Token;
import com.rmsftc.dataflow.BooleanNode;
import com.rmsftc.dataflow.Dataflow;
import com.rmsftc.dataflow.Node;

import java.util.function.Consumer;

/**
 * Bridge between dataflow nodes and cmd2 commands. A node graph becomes a
 * command: each loop tick advances the dataflow clock, evaluates the
 * graph, and finishes when the done condition holds.
 */
public final class DataflowCommands {
    private DataflowCommands() {
    }

    /**
     * Runs a dataflow graph as a command. {@code output} is evaluated (and
     * its subscribers fired) every tick; the command finishes when
     * {@code done} is true.
     */
    public static <T> CommandBase fromNode(Node<T> output, BooleanNode done,
                                           Token... requirements) {
        CommandBase command = new CommandBase("Dataflow") {
            @Override
            protected void loop() {
                Dataflow.tick();
                output.get();
            }

            @Override
            public boolean done() {
                return done.getAsBoolean();
            }
        };
        command.addRequirements(requirements);
        return command;
    }

    /** Runs a graph forever (until interrupted), writing output to {@code sink}. */
    public static <T> CommandBase runNode(Node<T> output, Consumer<T> sink,
                                          Token... requirements) {
        CommandBase command = new CommandBase("DataflowRun") {
            @Override
            protected void loop() {
                Dataflow.tick();
                sink.accept(output.get());
            }
        };
        command.addRequirements(requirements);
        return command;
    }
}
