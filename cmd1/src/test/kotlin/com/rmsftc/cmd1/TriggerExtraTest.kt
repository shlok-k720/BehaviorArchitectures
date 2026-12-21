package com.rmsftc.cmd1

import com.rmsftc.cmd1.cmd.Commands
import com.rmsftc.cmd1.scheduler.SchedulerImpl
import com.rmsftc.cmd1.trigger.DebounceType
import com.rmsftc.cmd1.trigger.Trigger
import java.util.function.BooleanSupplier
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Trigger bindings and combinators beyond TriggerTest. */
class TriggerExtraTest {

    @Test
    fun `trigger reports its condition value`() {
        var pressed = false
        val trigger = Trigger(BooleanSupplier { pressed }, SchedulerImpl())
        assertFalse(trigger.asBoolean)
        pressed = true
        assertTrue(trigger.asBoolean)
    }

    @Test
    fun `bindings return the same trigger for chaining`() {
        val trigger = Trigger(BooleanSupplier { false }, SchedulerImpl())
        assertSame(trigger, trigger.onTrue(Commands.none()))
        assertSame(trigger, trigger.onFalse(Commands.none()))
        assertSame(trigger, trigger.whileTrue(Commands.idle()))
        assertSame(trigger, trigger.whileFalse(Commands.idle()))
        assertSame(trigger, trigger.toggleOnTrue(Commands.idle()))
        assertSame(trigger, trigger.toggleOnFalse(Commands.idle()))
        assertSame(trigger, trigger.onChange(Commands.none()))
        assertSame(trigger, trigger.ifTrue(Commands.none()))
        assertSame(trigger, trigger.whileTrueContinuous(Commands.idle()))
    }

    @Test
    fun `onTrue does not fire for a condition that starts true`() {
        val scheduler = SchedulerImpl()
        var pressed = true
        var count = 0
        Trigger(BooleanSupplier { pressed }, scheduler)
            .onTrue(Commands.runOnce(Runnable { count++ }))
        scheduler.execute()
        assertEquals(0, count)
        pressed = false
        scheduler.execute()
        pressed = true
        scheduler.execute()
        assertEquals(1, count)
    }

    @Test
    fun `whileFalse runs while false and cancels when true`() {
        val scheduler = SchedulerImpl()
        var pressed = true
        val cmd = RunForeverCommand()
        Trigger(BooleanSupplier { pressed }, scheduler).whileFalse(cmd)
        scheduler.execute()
        assertFalse(scheduler.isScheduled(cmd))
        pressed = false
        scheduler.execute()
        assertTrue(scheduler.isScheduled(cmd))
        pressed = true
        scheduler.execute()
        assertFalse(scheduler.isScheduled(cmd))
        assertEquals(EndCondition.INTERRUPTED, cmd.lastEndCondition)
    }

    @Test
    fun `toggleOnFalse toggles on each falling edge`() {
        val scheduler = SchedulerImpl()
        var pressed = true
        val cmd = RunForeverCommand()
        Trigger(BooleanSupplier { pressed }, scheduler).toggleOnFalse(cmd)
        scheduler.execute()
        assertFalse(scheduler.isScheduled(cmd))
        pressed = false
        scheduler.execute()
        assertTrue(scheduler.isScheduled(cmd))
        pressed = true
        scheduler.execute()
        assertTrue(scheduler.isScheduled(cmd))
        pressed = false
        scheduler.execute()
        assertFalse(scheduler.isScheduled(cmd))
    }

    @Test
    fun `onChange fires on both edges`() {
        val scheduler = SchedulerImpl()
        var pressed = false
        var count = 0
        Trigger(BooleanSupplier { pressed }, scheduler)
            .onChange(Commands.runOnce(Runnable { count++ }))
        scheduler.execute()
        assertEquals(0, count)
        pressed = true
        scheduler.execute()
        assertEquals(1, count)
        pressed = false
        scheduler.execute()
        assertEquals(2, count)
    }

    @Test
    fun `or is true when either side is true`() {
        var a = false
        var b = false
        val scheduler = SchedulerImpl()
        val either = Trigger(BooleanSupplier { a }, scheduler)
            .or(Trigger(BooleanSupplier { b }, scheduler))
        assertFalse(either.asBoolean)
        a = true
        assertTrue(either.asBoolean)
        a = false
        b = true
        assertTrue(either.asBoolean)
        b = false
        assertFalse(either.asBoolean)
    }

    @Test
    fun `negate flips the condition and can be bound`() {
        val scheduler = SchedulerImpl()
        var pressed = true
        var count = 0
        val negated = Trigger(BooleanSupplier { pressed }, scheduler).negate()
        assertFalse(negated.asBoolean)
        negated.onTrue(Commands.runOnce(Runnable { count++ }))
        scheduler.execute()
        assertEquals(0, count)
        pressed = false
        scheduler.execute()
        assertEquals(1, count)
    }

    @Test
    fun `and binding fires only when both become true`() {
        val scheduler = SchedulerImpl()
        var a = false
        var b = false
        var count = 0
        Trigger(BooleanSupplier { a }, scheduler)
            .and(Trigger(BooleanSupplier { b }, scheduler))
            .onTrue(Commands.runOnce(Runnable { count++ }))
        a = true
        scheduler.execute()
        assertEquals(0, count)
        b = true
        scheduler.execute()
        assertEquals(1, count)
    }

    @Test
    fun `debounce falling waits to go false but goes true at once`() {
        val clock = FakeClock()
        var pressed = true
        val trigger = Trigger(BooleanSupplier { pressed }, SchedulerImpl(), clock)
            .debounce(100, DebounceType.FALLING)
        assertTrue(trigger.asBoolean)
        pressed = false
        assertTrue(trigger.asBoolean)
        clock.advanceMs(99)
        assertTrue(trigger.asBoolean)
        clock.advanceMs(1)
        assertFalse(trigger.asBoolean)
        pressed = true
        assertTrue(trigger.asBoolean)
    }

    @Test
    fun `debounce both delays both edges`() {
        val clock = FakeClock()
        var pressed = false
        val trigger = Trigger(BooleanSupplier { pressed }, SchedulerImpl(), clock)
            .debounce(100, DebounceType.BOTH)
        assertFalse(trigger.asBoolean)
        pressed = true
        assertFalse(trigger.asBoolean)
        clock.advanceMs(100)
        assertTrue(trigger.asBoolean)
        pressed = false
        assertTrue(trigger.asBoolean)
        clock.advanceMs(100)
        assertFalse(trigger.asBoolean)
    }

    @Test
    fun `debounce rising with a true start stays true`() {
        val clock = FakeClock()
        val trigger = Trigger(BooleanSupplier { true }, SchedulerImpl(), clock)
            .debounce(100, DebounceType.RISING)
        assertTrue(trigger.asBoolean)
    }

    @Test
    fun `multiPress rejects bad arguments`() {
        val trigger = Trigger(BooleanSupplier { false }, SchedulerImpl())
        assertThrows(IllegalArgumentException::class.java) {
            trigger.multiPress(0, 100)
        }
        assertThrows(IllegalArgumentException::class.java) {
            trigger.multiPress(2, -1)
        }
    }

    @Test
    fun `multiPress of one fires on the first press`() {
        val clock = FakeClock()
        var pressed = false
        val trigger = Trigger(BooleanSupplier { pressed }, SchedulerImpl(), clock)
            .multiPress(1, 500)
        assertFalse(trigger.asBoolean)
        pressed = true
        assertTrue(trigger.asBoolean)
        pressed = false
        assertFalse(trigger.asBoolean)
    }

    @Test
    fun `multiPress counts a fresh sequence after firing`() {
        val clock = FakeClock()
        var pressed = false
        val trigger = Trigger(BooleanSupplier { pressed }, SchedulerImpl(), clock)
            .multiPress(2, 500)
        fun press(): Boolean {
            pressed = true
            val value = trigger.asBoolean
            pressed = false
            trigger.asBoolean
            return value
        }
        assertFalse(press())
        clock.advanceMs(100)
        assertTrue(press())
        clock.advanceMs(100)
        assertFalse(press())
        clock.advanceMs(100)
        assertTrue(press())
    }

    @Test
    fun `debounce type values are complete`() {
        assertEquals(
            listOf(
                DebounceType.RISING,
                DebounceType.FALLING,
                DebounceType.BOTH
            ),
            DebounceType.values().toList()
        )
    }
}
