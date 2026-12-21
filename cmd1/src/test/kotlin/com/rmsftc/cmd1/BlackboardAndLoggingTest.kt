package com.rmsftc.cmd1

import com.rmsftc.cmd1.cmd.CommandImpl
import com.rmsftc.cmd1.cmd.groups.SequentialCommandGroup
import com.rmsftc.cmd1.scheduler.QueueScheduler
import com.rmsftc.cmd1.scheduler.SchedulerImpl
import com.rmsftc.utils.blackboard.Blackboard
import com.rmsftc.utils.logger.LogSystem
import com.rmsftc.utils.logger.Logger
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.function.BooleanSupplier

/** A command that records which board it runs with. */
class BoardCommand(
    private val results: List<Boolean> = listOf(false),
    vararg tokens: Any
) : CommandImpl() {
    var sawBoard: Blackboard? = null
        private set
    var onStart: ((Blackboard) -> Unit)? = null

    private var index = 0

    init {
        addRequirements(*tokens)
    }

    override fun start() {
        sawBoard = blackboard()
        onStart?.invoke(blackboard())
    }

    override fun loop() {}

    override fun isRunning(): Boolean {
        if (index < results.size) {
            return results[index++]
        }
        return false
    }

    override fun end(endCondition: EndCondition) {}
}

class BlackboardAndLoggingTest {

    private val events = ArrayList<Pair<String, String>>()
    private val recorder: LogSystem = LogSystem { caption, data, _ -> events.add(caption to data) }

    @BeforeEach
    fun attachRecorder() {
        Logger.reset()
        Logger.enableType(com.rmsftc.cmd1.logging.LogType.CMD1)
        Logger.attachLogger(recorder)
    }

    @AfterEach
    fun detachRecorder() {
        Logger.reset()
    }

    @Test
    fun `scheduler shares its board with scheduled commands`() {
        val board = Blackboard()
        val s = SchedulerImpl(blackboard = board)
        var seenBySecond: String? = null
        val first = BoardCommand()
        first.onStart = { it.set("shared", "ready") }
        val second = BoardCommand()
        second.onStart = { seenBySecond = it.getIfPresent("shared", String::class.java) }
        s.schedule(first)
        s.execute()
        s.schedule(second)
        s.execute()
        assertEquals(board, first.sawBoard)
        assertEquals(board, second.sawBoard)
        assertEquals("ready", seenBySecond)
    }

    @Test
    fun `group children share the scheduler board`() {
        val board = Blackboard()
        val s = SchedulerImpl(blackboard = board)
        val child1 = BoardCommand()
        val child2 = BoardCommand()
        val group = SequentialCommandGroup(child1, child2)
        s.schedule(group)
        s.execute()
        assertEquals(board, child1.sawBoard)
        assertEquals(board, child2.sawBoard)
    }

    @Test
    fun `logging records schedule, finish, cancel and interrupt`() {
        val s = SchedulerImpl(isOpModeActive = BooleanSupplier { true })
        val instant = BoardCommand()
        instant.name = "instant"
        s.schedule(instant)
        s.execute()
        assertTrue(events.contains(Captions.CMD_SCHEDULED to "name=instant"))
        assertTrue(events.contains(Captions.CMD_FINISHED to "name=instant"))

        val forever = RunForeverCommand("arm")
        forever.name = "forever"
        s.schedule(forever)
        s.execute()
        s.cancel(forever)
        assertTrue(events.contains(Captions.CMD_CANCELLED to "name=forever"))

        val holder = RunForeverCommand("arm")
        holder.name = "holder"
        s.schedule(holder)
        val interrupter = BoardCommand(listOf(false), "arm")
        interrupter.name = "interrupter"
        interrupter.priority = 10
        s.schedule(interrupter)
        assertTrue(events.contains(Captions.CMD_INTERRUPTED to "name=holder"))
        assertTrue(events.contains(Captions.CMD_SCHEDULED to "name=interrupter"))
    }

    @Test
    fun `queue scheduler shares its board and logs`() {
        val board = Blackboard()
        val s = QueueScheduler(board)
        val cmd = BoardCommand()
        cmd.name = "queued"
        s.schedule(cmd)
        s.execute()
        assertEquals(board, cmd.sawBoard)
        assertTrue(events.contains(Captions.CMD_SCHEDULED to "name=queued"))
        assertTrue(events.contains(Captions.CMD_FINISHED to "name=queued"))
    }

    @Test
    fun `an unscheduled command keeps its own board`() {
        val cmd = BoardCommand()
        cmd.execute()
        val board = cmd.sawBoard
        assertTrue(board != null)
        val other = BoardCommand()
        other.execute()
        assertNotEquals(board, other.sawBoard)
    }
}
