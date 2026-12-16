package com.rmsftc.fsm

import com.rmsftc.fsm.logging.Log
import com.rmsftc.fsm.logging.LogLevel
import com.rmsftc.fsm.logging.LogType
import com.rmsftc.utils.logger.Logger
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/** Typed logging: empty start warns, case failures log then propagate. */
class LoggingTest {

    private data class Event(
        val type: LogType,
        val level: LogLevel,
        val caption: String,
        val message: String
    )

    private val events = ArrayList<Event>()

    @BeforeEach
    fun capture() {
        Logger.reset()
        Log.setEnabledTypes(LogType.FSM)
        Log.setTypedSink { type, level, caption, message ->
            events.add(Event(type, level, caption, message))
        }
    }

    @AfterEach
    fun restore() {
        Log.setTypedSink(null)
        Log.setEnabledTypes(LogType.FSM)
        Logger.reset()
    }

    @Test
    fun `starting an empty machine warns instead of silently doing nothing`() {
        StateMachine().start()
        assertEquals(1, events.size)
        assertEquals(LogLevel.WARN, events[0].level)
        assertEquals(Captions.FSM_START_IGNORED, events[0].caption)
    }

    @Test
    fun `a throwing case logs an error and still propagates`() {
        val boom = object : Case(State.of("boom")) {
            override fun onExecute() {
                throw IllegalStateException("case boom")
            }
        }
        val machine = StateMachine(boom)
        machine.start()
        assertThrows(IllegalStateException::class.java) { machine.update() }
        val errors = events.filter { it.caption == Captions.FSM_ERROR }
        assertEquals(1, errors.size)
        assertEquals(LogLevel.ERROR, errors[0].level)
        assertTrue(errors[0].message.contains("state=boom"))
    }

    @Test
    fun `quiet filter drops lifecycle info but not warnings`() {
        Log.setEnabledTypes()
        val machine = StateMachine(TestCase(State.of("a")))
        machine.start()
        machine.stop()
        assertTrue(events.isEmpty(), "entered/exited/stopped are INFO")

        StateMachine().start()
        assertEquals(1, events.size)
        assertEquals(LogLevel.WARN, events[0].level)
    }
}
