package com.rmsftc.ftc

import com.rmsftc.cmd2.frp.Streams
import com.rmsftc.cmd2.requirements.Token
import com.rmsftc.utils.logger.LogSystem
import com.rmsftc.utils.logger.Logger
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.io.File
import java.nio.file.Files

/**
 * Fault registry, crash capture, and session header/file: the
 * opt-in pieces around enableLogging. Quiet by default throughout.
 */
class FaultsTest {

    private val events = ArrayList<Pair<String, String>>()
    private val recorder: LogSystem = LogSystem { caption, data, _ ->
        events.add(caption to data)
    }
    private var telemetryLogger: LogSystem? = null

    @BeforeEach
    fun setUp() {
        Logger.reset()
        Logger.attachLogger(recorder)
        Faults.reset()
        Faults.setRegistry(null)
        CrashCapture.uninstall()
    }

    @AfterEach
    fun tearDown() {
        telemetryLogger?.let(Logger::removeLogger)
        telemetryLogger = null
        CrashCapture.uninstall()
        Faults.setRegistry(null)
        Faults.reset()
        ArchitectureManager().wireLogging()
        com.rmsftc.cmd1.logging.Log.setTypedSink(null)
        com.rmsftc.fsm.logging.Log.setTypedSink(null)
        com.rmsftc.bttree.logging.Log.setTypedSink(null)
        com.rmsftc.cmd2.logging.Log.setTypedSink(null)
        com.rmsftc.actors.logging.Log.setTypedSink(null)
        com.rmsftc.dataflow.logging.Log.setTypedSink(null)
        com.rmsftc.goap.logging.Log.setTypedSink(null)
        com.rmsftc.cmd1.logging.Faults.setSink(null)
        com.rmsftc.cmd2.logging.Faults.setSink(null)
        com.rmsftc.actors.logging.Faults.setSink(null)
        com.rmsftc.goap.logging.Faults.setSink(null)
        Logger.reset()
    }

    @Test
    fun `registry counts active cleared and one line`() {
        Faults.raise(BAFault.GOAP_NO_PLAN, "no plan for goal score")
        Faults.raise(BAFault.GOAP_NO_PLAN, "no plan for goal score")
        Faults.raise(BAFault.CRASH, "thread main: boom")
        Faults.clear(BAFault.CRASH)

        assertEquals(2L, Faults.count(BAFault.GOAP_NO_PLAN))
        assertTrue(Faults.isActive(BAFault.GOAP_NO_PLAN))
        assertFalse(Faults.isActive(BAFault.CRASH))
        assertEquals(setOf(BAFault.GOAP_NO_PLAN), Faults.activeFaults())
        assertEquals(
            "no plan for goal score", Faults.lastDetail(BAFault.GOAP_NO_PLAN)
        )
        // Declaration order, one line.
        assertEquals(
            "faults: GOAP_NO_PLAN x2 (active), CRASH x1",
            Faults.telemetryLine()
        )
        // Only transitions log: two raises of one fault = one WARN,
        // one clear = one INFO. Never one line per raise.
        assertEquals(3, events.size, "$events")
        assertTrue(events.all { it.first == "Fault" }, "$events")
    }

    @Test
    fun `registry can be swapped for an adapter`() {
        val seen = ArrayList<String>()
        val adapter = object : FaultRegistry {
            override fun raise(fault: BAFault, detail: String) {
                seen.add("raise $fault $detail")
            }

            override fun clear(fault: BAFault) {
                seen.add("clear $fault")
            }

            override fun count(fault: BAFault): Long = 7
            override fun isActive(fault: BAFault): Boolean = true
            override fun activeFaults(): Set<BAFault> = setOf(BAFault.CRASH)
            override fun lastDetail(fault: BAFault): String = "adapted"
            override fun telemetryLine(): String = "faults: adapted"
            override fun reset() {
                seen.add("reset")
            }
        }
        Faults.setRegistry(adapter)
        Faults.raise(BAFault.CRASH, "boom")
        Faults.clear(BAFault.CRASH)
        assertEquals(listOf("raise CRASH boom", "clear CRASH"), seen)
        assertEquals(7L, Faults.count(BAFault.CRASH))
        assertEquals("faults: adapted", Faults.telemetryLine())

        Faults.setRegistry(null)
        assertEquals("faults: none", Faults.telemetryLine())
    }

    @Test
    fun `wireFaults alone wires faults without log wiring`() {
        val manager = ArchitectureManager()
        manager.wireFaults()
        val arm = Token.of("arm")
        val holder = Streams.run(Runnable { }).requiring(arm)
            .withName("holder")
        holder.withPriority(10)
        manager.scheduleStream(holder)
        manager.scheduleStream(
            Streams.run(Runnable { }).requiring(arm).withName("junior")
        )
        assertEquals(1L, Faults.count(BAFault.CMD2_COMMAND_REJECTED))
        assertTrue(Faults.isActive(BAFault.CMD2_COMMAND_REJECTED))
    }

    @Test
    fun `crash capture is opt-in idempotent and chains`() {
        assertFalse(CrashCapture.isInstalled())
        val manager = ArchitectureManager()
        telemetryLogger = manager.enableLogging(RecordingTelemetry())
        assertFalse(CrashCapture.isInstalled(), "quiet default: no capture")

        manager.installCrashCapture()
        assertTrue(CrashCapture.isInstalled())
        manager.installCrashCapture() // idempotent
        assertTrue(CrashCapture.isInstalled())

        // Drive the BA half of the chain directly: raises the fault,
        // chains to the previous handler (none here, so it prints
        // and returns). The crash log line is FTCUtils' half.
        CrashCapture.handle(
            Thread.currentThread(), RuntimeException("simulated crash")
        )
        assertEquals(1L, Faults.count(BAFault.CRASH))
        assertTrue(Faults.isActive(BAFault.CRASH))
        assertTrue(
            Faults.lastDetail(BAFault.CRASH).contains("simulated crash"),
            Faults.lastDetail(BAFault.CRASH)
        )

        assertTrue(CrashCapture.uninstall())
        assertFalse(CrashCapture.isInstalled())
    }

    @Test
    fun `enableLogging crash option installs capture`() {
        val manager = ArchitectureManager()
        telemetryLogger = manager.enableLogging(
            RecordingTelemetry(), true, BAType.CMD2
        )
        assertTrue(CrashCapture.isInstalled())
        assertTrue(Logger.isTypeEnabled(BAType.CMD2))
        assertFalse(Logger.isTypeEnabled(BAType.GOAP))
    }

    @Test
    fun `session header and per-opmode file name`() {
        val manager = ArchitectureManager()
        telemetryLogger = manager.enableLogging(RecordingTelemetry())
        val header = manager.logSessionHeader("My Auto!")
        assertTrue(header.contains("opMode=My Auto!"), header)
        assertTrue(header.contains("started="), header)
        // Header reaches sinks even in the quiet configuration.
        assertTrue(
            events.any { it.first == "com.rmsftc.ftc: Session" },
            "$events"
        )

        val name = manager.sessionLogFileName("My Auto!")
        assertTrue(
            name.matches(Regex("""\d{4}-\d{2}-\d{2}_\d{6}_My_Auto\.log""")),
            name
        )
        assertTrue(
            manager.sessionLogFileName("///")
                .matches(Regex("""\d{4}-\d{2}-\d{2}_\d{6}_OpMode\.log"""))
        )
    }

    @Test
    fun `file logging writes header and warnings to per-opmode file`() {
        val manager = ArchitectureManager()
        telemetryLogger = manager.enableLogging(RecordingTelemetry())
        val dir = Files.createTempDirectory("ba-log-test").toFile()
        try {
            val sink = manager.enableFileLogging("FileSim", dir)
            assertNotNull(sink)
            Logger.warn(BAType.CMD2, "test", "a warning for the file")
            Logger.info(BAType.CMD2, "test", "quiet info stays out")
            Logger.removeLogger(sink)
            sink!!.close()

            val files = dir.listFiles()!!.toList()
            assertEquals(1, files.size)
            assertTrue(files[0].name.endsWith("_FileSim.log"), files[0].name)
            val text = files[0].readText()
            assertTrue(text.contains("# opMode: FileSim"), text)
            assertTrue(text.contains("a warning for the file"), text)
            assertFalse(text.contains("quiet info stays out"), text)
        } finally {
            dir.listFiles()?.forEach(File::delete)
            dir.delete()
        }
    }

    @Test
    fun `file logging failure returns null instead of throwing`() {
        val manager = ArchitectureManager()
        telemetryLogger = manager.enableLogging(RecordingTelemetry())
        // A regular file where the directory should be: cannot open.
        val blocker = Files.createTempFile("ba-log-blocker", ".tmp").toFile()
        try {
            val sink = manager.enableFileLogging(
                "FileSim", File(blocker, "nested")
            )
            assertNull(sink)
            assertTrue(
                events.any { it.second.contains("could not open log file") },
                "$events"
            )
        } finally {
            blocker.delete()
        }
    }
}
