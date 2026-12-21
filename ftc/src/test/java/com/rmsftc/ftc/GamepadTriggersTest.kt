@file:Suppress("DEPRECATION")

package com.rmsftc.ftc

// ArchitectureManager is deprecated for OpMode code (use
// ArchitecturalOpMode delegates); these tests exercise it directly.

import com.qualcomm.robotcore.hardware.Gamepad
import com.rmsftc.cmd1.cmd.Commands
import com.rmsftc.cmd2.frp.Streams
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.function.DoubleSupplier

class GamepadTriggersTest {

    @AfterEach
    fun tearDown() {
        ArchitectureManager().invalidateAll()
    }

    @Test
    fun `button onTrue fires on rising edge only`() {
        val manager = ArchitectureManager()
        val gamepad = Gamepad()
        var presses = 0
        manager.gamepadTriggers(gamepad).a
            .onTrue(Commands.runOnce(Runnable { presses++ }))
        manager.tickAll()
        assertEquals(0, presses)
        gamepad.a = true
        manager.tickAll()
        assertEquals(1, presses)
        manager.tickAll() // held: no refire
        assertEquals(1, presses)
        gamepad.a = false
        manager.tickAll()
        gamepad.a = true
        manager.tickAll()
        assertEquals(2, presses)
    }

    @Test
    fun `whileTrue runs while held and cancels on release`() {
        val manager = ArchitectureManager()
        val gamepad = Gamepad()
        var runs = 0
        manager.gamepadTriggers(gamepad).leftBumper
            .whileTrue(Commands.run(Runnable { runs++ }, "intake"))
        gamepad.left_bumper = true
        manager.tickAll()
        manager.tickAll()
        val held = runs
        assertTrue(held >= 1)
        gamepad.left_bumper = false
        manager.tickAll()
        manager.tickAll()
        assertEquals(held, runs)
    }

    @Test
    fun `analog trigger threshold is strict greater-than`() {
        val manager = ArchitectureManager()
        val gamepad = Gamepad()
        var presses = 0
        val trigger = manager.gamepadTriggers(gamepad).leftTrigger(0.5)
        trigger.onTrue(Commands.runOnce(Runnable { presses++ }))
        gamepad.left_trigger = 0.5f // at threshold: not pressed
        manager.tickAll()
        assertEquals(0, presses)
        gamepad.left_trigger = 0.51f
        manager.tickAll()
        assertEquals(1, presses)
        // Same threshold returns the same trigger; default is 0.5.
        assertSame(trigger, manager.gamepadTriggers(gamepad).leftTrigger(0.5))
        assertSame(trigger, manager.gamepadTriggers(gamepad).leftTrigger())
    }

    @Test
    fun `right trigger and pressed fields`() {
        val manager = ArchitectureManager()
        val gamepad = Gamepad()
        var right = 0
        var pressed = 0
        manager.gamepadTriggers(gamepad).rightTrigger(0.25)
            .onTrue(Commands.runOnce(Runnable { right++ }))
        manager.gamepadTriggers(gamepad).leftTriggerPressed
            .onTrue(Commands.runOnce(Runnable { pressed++ }))
        gamepad.right_trigger = 0.3f
        gamepad.left_trigger_pressed = true
        manager.tickAll()
        assertEquals(1, right)
        assertEquals(1, pressed)
    }

    @Test
    fun `axis thresholds for sticks`() {
        val manager = ArchitectureManager()
        val gamepad = Gamepad()
        var ups = 0
        manager.gamepadTriggers(gamepad)
            .axisLessThan(DoubleSupplier { gamepad.left_stick_y.toDouble() }, -0.5)
            .onTrue(Commands.runOnce(Runnable { ups++ }))
        gamepad.left_stick_y = -0.9f // pushed up
        manager.tickAll()
        assertEquals(1, ups)
    }

    @Test
    fun `threshold validation names the accessor`() {
        val manager = ArchitectureManager()
        val gamepad = Gamepad()
        val e1 = assertThrows(IllegalArgumentException::class.java) {
            manager.gamepadTriggers(gamepad).leftTrigger(1.5)
        }
        assertTrue(e1.message!!.contains("leftTrigger"), e1.message)
        val e2 = assertThrows(IllegalArgumentException::class.java) {
            manager.gamepadStreamTriggers(gamepad).rightTrigger(-0.1)
        }
        assertTrue(e2.message!!.contains("rightTrigger"), e2.message)
        val e3 = assertThrows(IllegalArgumentException::class.java) {
            manager.gamepadTriggers(gamepad)
                .axisGreaterThan(DoubleSupplier { 0.0 }, 2.0)
        }
        assertTrue(e3.message!!.contains("axisGreaterThan"), e3.message)
    }

    @Test
    fun `stream triggers schedule streams on tickAll`() {
        val manager = ArchitectureManager()
        val gamepad = Gamepad()
        var presses = 0
        manager.gamepadStreamTriggers(gamepad).x
            .onTrue(Streams.runOnce(Runnable { presses++ }))
        manager.tickAll()
        assertEquals(0, presses)
        gamepad.x = true
        manager.tickAll()
        manager.tickAll()
        assertEquals(1, presses)
    }

    @Test
    fun `stream analog threshold`() {
        val manager = ArchitectureManager()
        val gamepad = Gamepad()
        var presses = 0
        manager.gamepadStreamTriggers(gamepad).leftTrigger()
            .onTrue(Streams.runOnce(Runnable { presses++ }))
        gamepad.left_trigger = 0.4f
        manager.tickAll()
        assertEquals(0, presses)
        gamepad.left_trigger = 0.6f
        manager.tickAll()
        manager.tickAll()
        assertEquals(1, presses)
    }

    @Test
    fun `bindings die on invalidateAll and fresh triggers are built after`() {
        val manager = ArchitectureManager()
        val gamepad = Gamepad()
        var presses = 0
        val before = manager.gamepadTriggers(gamepad)
        before.a.onTrue(Commands.runOnce(Runnable { presses++ }))
        manager.invalidateAll()
        gamepad.a = true
        manager.tickAll()
        assertEquals(0, presses, "old binding must not fire after invalidateAll")
        val after = manager.gamepadTriggers(gamepad)
        assertTrue(before !== after, "fresh GamepadTriggers after invalidateAll")
    }

    @Test
    fun `every button accessor reads its gamepad field`() {
        val manager = ArchitectureManager()
        val gamepad = Gamepad()
        val triggers = manager.gamepadTriggers(gamepad)
        // getAsBoolean reads the live field without needing a tick.
        assertEquals(false, triggers.dpadUp.asBoolean)
        gamepad.dpad_up = true
        assertEquals(true, triggers.dpadUp.asBoolean)
        gamepad.guide = true
        assertEquals(true, triggers.guide.asBoolean)
        gamepad.right_stick_button = true
        assertEquals(true, triggers.rightStickButton.asBoolean)
        assertEquals(false, triggers.start.asBoolean)
    }
}
