package com.rmsftc.ftc.inspect;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * The watched keys of one blackboard at one moment.
 *
 * <p>Why "watched" keys: FTCUtils' {@code Blackboard} (v0.3.1) has no way
 * to list the keys it holds — values can only be read back by a key you
 * already know. So the inspector shows the keys you register with
 * {@link Inspector#watchBlackboard(String, com.rmsftc.utils.blackboard.Blackboard, String...)}
 * and says so on the page, instead of pretending the board is empty. If a
 * later FTCUtils adds key listing, this snapshot can show everything
 * without an API change here.
 */
public final class BlackboardSnapshot {

    /** One watched key and its current value. */
    public static final class Entry {
        private final String key;
        private final boolean present;
        private final String value;
        private final String type;

        public Entry(String key, boolean present, String value, String type) {
            this.key = key;
            this.present = present;
            this.value = value;
            this.type = type;
        }

        public String getKey() {
            return key;
        }

        /** False when nothing is stored under this key right now. */
        public boolean isPresent() {
            return present;
        }

        /** Value as text, or null when the key is absent. */
        public String getValue() {
            return value;
        }

        /** Simple class name of the value, or null when absent. */
        public String getType() {
            return type;
        }

        @Override
        public String toString() {
            return key + (present ? " = " + value : " (absent)");
        }
    }

    private final String name;
    private final List<Entry> entries;

    public BlackboardSnapshot(String name, List<Entry> entries) {
        this.name = name;
        this.entries = Collections.unmodifiableList(new ArrayList<>(entries));
    }

    /** The name this board was registered under, e.g. {@code "shared"}. */
    public String getName() {
        return name;
    }

    /** Watched keys, in registration order. */
    public List<Entry> getEntries() {
        return entries;
    }

    @Override
    public String toString() {
        return "Blackboard[" + name + ": " + entries + "]";
    }
}
