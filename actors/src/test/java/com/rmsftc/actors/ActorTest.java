package com.rmsftc.actors;

import com.rmsftc.actors.core.Actor;
import com.rmsftc.actors.core.ActorRef;
import com.rmsftc.actors.core.Actors;
import com.rmsftc.actors.messaging.AskHandle;
import com.rmsftc.actors.supervision.SupervisionStrategy;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ActorTest {
    abstract static class Msg {
        private Msg() {
        }

        abstract void apply(Worker worker);

        static final class Add extends Msg {
            final int value;

            Add(int value) {
                this.value = value;
            }

            void apply(Worker worker) {
                worker.total += value;
            }
        }

        static final class Boom extends Msg {
            void apply(Worker worker) {
                throw new RuntimeException("boom");
            }
        }

        static final class GetTotal extends Msg {
            final ActorRef<Integer> replyTo;

            GetTotal(ActorRef<Integer> replyTo) {
                this.replyTo = replyTo;
            }

            void apply(Worker worker) {
                replyTo.tell(worker.total);
            }
        }
    }

    static class Worker extends Actor<Msg> {
        int total;

        Worker() {
            super("worker");
        }

        @Override
        protected SupervisionStrategy supervisionStrategy() {
            return SupervisionStrategy.RESUME;
        }

        @Override
        protected void receive(Msg message) {
            message.apply(this);
        }
    }

    @AfterEach
    void tearDown() {
        Actors.reset();
    }

    @Test
    void tellAskAndSupervision() {
        Worker worker = new Worker();
        ActorRef<Msg> ref = Actors.spawn(worker);
        ref.tell(new Msg.Add(5));
        ref.tell(new Msg.Boom());
        ref.tell(new Msg.Add(3));
        Actors.tick();
        assertEquals(8, worker.total);
        assertEquals(1, Actors.deadLetters().size());
        AskHandle<Integer> ask = ref.ask(Msg.GetTotal::new);
        Actors.tick();
        Actors.tick();
        assertTrue(ask.isDone());
        assertEquals(8, ask.get());
    }
}
