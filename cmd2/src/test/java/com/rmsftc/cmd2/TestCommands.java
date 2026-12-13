package com.rmsftc.cmd2;

import com.rmsftc.cmd2.behavior.EndCondition;
import com.rmsftc.cmd2.command.CommandBase;
import com.rmsftc.cmd2.requirements.Token;

import java.util.ArrayList;
import java.util.List;

/** Recording commands/tokens shared by the cmd2 tests. */
final class TestCommands {
    private TestCommands() {
    }

    static Token token(String name) {
        return Token.of(name);
    }

    static Recording recording(String name, Token... requirements) {
        return new Recording(name, requirements);
    }

    static class Recording extends CommandBase<Recording> {
        int initializeCount;
        int loopCount;
        int resumeCount;
        int donePollCount;
        final List<EndCondition> ends = new ArrayList<>();
        private int finishAfter = Integer.MAX_VALUE;

        Recording(String name, Token... requirements) {
            super(name);
            addRequirements(requirements);
        }

        /** Finishes on the n-th loop tick (1 = first tick). */
        Recording finishesAfter(int ticks) {
            finishAfter = ticks;
            return this;
        }

        @Override
        public void initialize() {
            initializeCount++;
        }

        @Override
        protected void loop() {
            loopCount++;
        }

        @Override
        public void resume() {
            resumeCount++;
        }

        @Override
        public boolean done() {
            donePollCount++;
            return loopCount >= finishAfter;
        }

        @Override
        public void end(EndCondition condition) {
            ends.add(condition);
        }
    }
}
