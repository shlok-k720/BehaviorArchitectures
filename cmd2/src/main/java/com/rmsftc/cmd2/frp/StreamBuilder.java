package com.rmsftc.cmd2.frp;

import com.rmsftc.cmd2.behavior.BlockedBehavior;
import com.rmsftc.cmd2.behavior.ConflictBehavior;
import com.rmsftc.cmd2.behavior.EndCondition;
import com.rmsftc.cmd2.behavior.InterruptionBehavior;
import com.rmsftc.cmd2.priority.Priority;
import com.rmsftc.cmd2.requirements.Token;

import java.util.HashSet;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * Builds a {@link Stream} step by step: a value supplier, an optional
 * completion condition, subscribers, and scheduling metadata.
 *
 * <pre>
 * Stream&lt;Double&gt; speed = new StreamBuilder&lt;Double&gt;()
 *         .named("ShooterSpeed")
 *         .source(shooter::getVelocity)
 *         .requiring(shooter)
 *         .until(v -&gt; v &gt;= 2800)
 *         .onValue(v -&gt; telemetry.addData("speed", v))
 *         .build();
 * </pre>
 */
public class StreamBuilder<T> {
    private String name = "Stream";
    private Supplier<T> source;
    private Predicate<T> completion;
    private Consumer<T> subscriber;
    private final Set<Token> requirements = new HashSet<>();
    private Priority priority = Priority.defaultPriority();
    private InterruptionBehavior interruptionBehavior = InterruptionBehavior.CANCEL_SELF;
    private BlockedBehavior blockedBehavior = BlockedBehavior.CANCEL;
    private ConflictBehavior conflictBehavior = ConflictBehavior.OVERRIDE;

    public StreamBuilder<T> named(String name) {
        this.name = name;
        return this;
    }

    public StreamBuilder<T> source(Supplier<T> source) {
        this.source = source;
        return this;
    }

    /** The stream finishes when its value satisfies the condition. */
    public StreamBuilder<T> until(Predicate<T> completion) {
        this.completion = completion;
        return this;
    }

    /** Called on every value change while scheduled. */
    public StreamBuilder<T> onValue(Consumer<T> subscriber) {
        this.subscriber = subscriber;
        return this;
    }

    public StreamBuilder<T> requiring(Token... tokens) {
        for (Token token : tokens) {
            requirements.add(token);
        }
        return this;
    }

    public StreamBuilder<T> priority(int priority) {
        this.priority = new Priority(priority);
        return this;
    }

    public StreamBuilder<T> interruptionBehavior(InterruptionBehavior behavior) {
        this.interruptionBehavior = behavior;
        return this;
    }

    public StreamBuilder<T> blockedBehavior(BlockedBehavior behavior) {
        this.blockedBehavior = behavior;
        return this;
    }

    public StreamBuilder<T> conflictBehavior(ConflictBehavior behavior) {
        this.conflictBehavior = behavior;
        return this;
    }

    public Stream<T> build() {
        if (source == null) {
            throw new IllegalStateException("StreamBuilder needs a source()");
        }
        Stream<T> stream = Streams.source(source);
        stream.withName(name);
        if (completion != null) {
            stream = stream.until(completion);
            stream.withName(name);
        }
        if (subscriber != null) {
            stream.subscribe(subscriber);
        }
        stream.addRequirements(requirements.toArray(new Token[0]));
        stream.withPriority(priority.getValue());
        stream.withInterruptionBehavior(interruptionBehavior);
        stream.withConflictBehavior(conflictBehavior);
        stream.withBlockedBehavior(blockedBehavior);
        return stream;
    }
}
