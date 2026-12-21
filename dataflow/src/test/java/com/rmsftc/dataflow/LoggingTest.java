package com.rmsftc.dataflow;

import com.rmsftc.utils.logger.LogLevel;
import com.rmsftc.utils.logger.Logger;
import com.rmsftc.dataflow.logging.LogType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import java.util.ArrayList;
import java.util.List;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Typed logging: reset counts, resetter and tick failures, and
 * duplicate node names are visible; quiet drops INFO only.
 */
class LoggingTest {

    private final List<String> events = new ArrayList<>();
    private final List<LogLevel> levels = new ArrayList<>();

    @BeforeEach
    void capture() {
        Logger.reset();
        Logger.setEnabledTypes(LogType.DATAFLOW);
        Logger.attachSink((type, level, caption, message) -> {
            assertEquals(LogType.DATAFLOW, type);
            levels.add(level);
            events.add(caption + ": " + message);
        });
    }

    @AfterEach
    void restore() {
        Logger.reset();
                    }

    @Test
    void resetLogsRegistryCounts() {
        DataflowRuntimeImpl runtime = new DataflowRuntimeImpl();
        Nodes.doubleSource(runtime, () -> 1).named("speed")
                .subscribeDouble(v -> {
                });
        runtime.reset();
        assertTrue(events.stream().anyMatch(line ->
                line.contains("reset") && line.contains("1 subscriptions")
                        && line.contains("1 named nodes")));
    }

    @Test
    void everyResetterFailureIsLoggedAndFirstIsRethrown() {
        DataflowRuntimeImpl runtime = new DataflowRuntimeImpl();
        runtime.registerReset(() -> {
            throw new IllegalStateException("first");
        });
        runtime.registerReset(() -> {
            throw new IllegalStateException("second");
        });
        IllegalStateException thrown = assertThrows(
                IllegalStateException.class, runtime::reset);
        assertEquals("first", thrown.getMessage());
        assertEquals(2, events.stream()
                .filter(line -> line.contains("resetter threw")).count());
        assertTrue(levels.stream().allMatch(l -> l == LogLevel.ERROR
                || l == LogLevel.INFO));
    }

    @Test
    void aThrowingSubscriberLogsTheNodeNameAndPropagates() {
        DataflowRuntimeImpl runtime = new DataflowRuntimeImpl();
        Nodes.doubleSource(runtime, () -> 1).named("speed")
                .subscribeDouble(v -> {
                    throw new IllegalStateException("motor boom");
                });
        assertThrows(IllegalStateException.class, runtime::tick);
        assertTrue(events.stream().anyMatch(line ->
                line.contains("'speed'") && line.contains("motor boom")));
        assertTrue(levels.contains(LogLevel.ERROR));
    }

    @Test
    void duplicateNodeNamesWarn() {
        DataflowRuntimeImpl runtime = new DataflowRuntimeImpl();
        Nodes.doubleSource(runtime, () -> 1).named("speed");
        Nodes.doubleSource(runtime, () -> 2).named("speed");
        assertTrue(events.stream().anyMatch(line ->
                line.contains("duplicate node name 'speed'")));
        assertTrue(levels.contains(LogLevel.WARN));
    }

    @Test
    void quietFilterDropsResetInfoButNotErrors() {
        Logger.setEnabledTypes();
        DataflowRuntimeImpl runtime = new DataflowRuntimeImpl();
        runtime.registerReset(() -> {
            throw new IllegalStateException("boom");
        });
        assertThrows(IllegalStateException.class, runtime::reset);
        assertTrue(events.stream().noneMatch(line ->
                line.contains("stateful nodes")));
        assertTrue(events.stream().anyMatch(line ->
                line.contains("resetter threw")));
    }
}
