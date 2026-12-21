package com.rmsftc.cmd1

import com.rmsftc.cmd1.cmd.CommandBase
import com.rmsftc.cmd1.cmd.NotifierCommand
import com.rmsftc.utils.logger.LogLevel
import com.rmsftc.utils.logger.Logger
import com.rmsftc.utils.logger.LogType as FtcLogType
import com.rmsftc.cmd1.logging.LogType
import com.rmsftc.cmd1.scheduler.SchedulerImpl
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.Collections
import java.util.concurrent.atomic.AtomicBoolean
import java.util.function.BooleanSupplier

/**
 * Typed logging: rejections and queueing are visible, errors are logged
 * before they propagate, and the quiet filter drops INFO but never
 * WARN/ERROR.
 */
class LoggingTest {

    private data class Event(
        val type: FtcLogType,
        val level: LogLevel,
        val caption: String,
        val message: String
    )

    private val events: MutableList<Event> =
        Collections.synchronizedList(ArrayList())

    @BeforeEach
    fun capture() {
        Logger.reset()
        Logger.setEnabledTypes(LogType.CMD1)
        Logger.attachSink { type, level, caption, message ->
            events.add(Event(type, level, caption, message))
        }
    }

    @AfterEach
    fun restore() {
        Logger.reset()
    }

    private fun named(command: CommandBase, name: String): CommandBase {
        command.name = name
        return command
    }

    @Test
    fun `rejections log at warn with the reason and holders`() {
        val scheduler = SchedulerImpl()
        val holder = named(RunForeverCommand("arm"), "holder")
        holder.priority = 10
        assertEquals(ScheduleResult.SCHEDULED, scheduler.schedule(holder))

        val blocked = named(RunForeverCommand("arm"), "blocked")
        assertEquals(
            ScheduleResult.BLOCKED_BY_HIGHER_PRIORITY,
            scheduler.schedule(blocked)
        )
        assertEquals(
            ScheduleResult.ALREADY_RUNNING,
            scheduler.schedule(holder)
        )

        val disabled = SchedulerImpl(isOpModeActive = BooleanSupplier { false })
        assertEquals(
            ScheduleResult.REJECTED_WHILE_DISABLED,
            disabled.schedule(named(RunForeverCommand(), "off"))
        )

        val rejections = events.filter { it.caption == Captions.CMD_REJECTED }
        assertEquals(3, rejections.size)
        assertTrue(rejections.all { it.level == LogLevel.WARN })
        assertTrue(rejections.all { it.type == LogType.CMD1 })
        assertTrue(rejections[0].message.contains("name=blocked"))
        assertTrue(rejections[0].message.contains("BLOCKED_BY_HIGHER_PRIORITY"))
        assertTrue(rejections[0].message.contains("holders=holder"))
        assertTrue(rejections[1].message.contains("ALREADY_RUNNING"))
        assertTrue(rejections[2].message.contains("REJECTED_WHILE_DISABLED"))
    }

    @Test
    fun `queued commands log when parked and when cancelled`() {
        val scheduler = SchedulerImpl()
        val holder = named(RunForeverCommand("arm"), "holder")
        holder.priority = 10
        scheduler.schedule(holder)

        val queued = named(RunForeverCommand("arm"), "queued")
        queued.blockedBehavior = BlockedBehavior.QUEUE
        assertEquals(ScheduleResult.QUEUED, scheduler.schedule(queued))
        scheduler.cancel(queued)

        assertTrue(events.any {
            it.caption == Captions.CMD_QUEUED &&
                it.message.contains("name=queued")
        })
        assertTrue(events.any {
            it.caption == Captions.CMD_CANCELLED &&
                it.message.contains("name=queued,queued=true")
        })
    }

    @Test
    fun `a throwing command logs an error and still propagates`() {
        val scheduler = SchedulerImpl()
        val boom = object : CommandBase() {
            override fun start() {}
            override fun loop() {
                throw IllegalStateException("boom")
            }

            override fun isRunning(): Boolean = true
            override fun end(endCondition: EndCondition) {}
        }
        boom.name = "boom"
        scheduler.schedule(boom)
        assertThrows(IllegalStateException::class.java) {
            scheduler.execute()
        }
        val errors = events.filter { it.caption == Captions.CMD_ERROR }
        assertEquals(1, errors.size)
        assertEquals(LogLevel.ERROR, errors[0].level)
        assertTrue(errors[0].message.contains("name=boom"))
        assertTrue(errors[0].message.contains("boom"))
    }

    @Test
    fun `quiet filter drops info but warn and error always pass`() {
        Logger.setEnabledTypes() // quiet: nothing opted in
        val scheduler = SchedulerImpl()
        val holder = named(RunForeverCommand("arm"), "holder")
        holder.priority = 10
        scheduler.schedule(holder) // INFO scheduled: dropped
        scheduler.schedule(named(RunForeverCommand("arm"), "blocked"))
        Logger.error(LogType.CMD1, Captions.CMD_ERROR, "name=x,error=y")

        assertTrue(events.none { it.level == LogLevel.INFO })
        assertEquals(
            listOf(LogLevel.WARN, LogLevel.ERROR),
            events.map { it.level }
        )

        // Opting the type back in restores info events.
        Logger.setEnabledTypes(LogType.CMD1)
        scheduler.cancel(holder)
        assertTrue(events.any { it.level == LogLevel.INFO })
    }

    @Test
    fun `a throwing sink never breaks scheduling`() {
        Logger.attachSink { _, _, _, _ -> throw RuntimeException("sink boom") }
        val scheduler = SchedulerImpl()
        val command = named(RunForeverCommand(), "fine")
        assertEquals(ScheduleResult.SCHEDULED, scheduler.schedule(command))
        scheduler.execute()
        scheduler.cancel(command)
    }

    @Test
    fun `notifier logs a failure once per streak`() {
        val failing = AtomicBoolean(true)
        val notifier = NotifierCommand(
            Runnable {
                if (failing.get()) throw IllegalStateException("notifier boom")
            },
            5
        )
        notifier.name = "notifier"
        val scheduler = SchedulerImpl()
        scheduler.schedule(notifier)
        try {
            scheduler.execute() // starts the thread
            waitForErrors(1)
            Thread.sleep(60)
            assertEquals(1, errorCount(), "repeats are not logged again")

            failing.set(false)
            Thread.sleep(60) // a successful run re-arms the log
            failing.set(true)
            waitForErrors(2)
        } finally {
            scheduler.cancel(notifier)
        }
    }

    private fun errorCount(): Int =
        events.count { it.caption == Captions.CMD_ERROR }

    private fun waitForErrors(count: Int) {
        val deadline = System.currentTimeMillis() + 5000
        while (errorCount() < count && System.currentTimeMillis() < deadline) {
            Thread.sleep(5)
        }
        assertEquals(count, errorCount())
    }
}
