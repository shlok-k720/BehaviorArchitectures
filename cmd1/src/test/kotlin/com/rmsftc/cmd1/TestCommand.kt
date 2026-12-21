package com.rmsftc.cmd1

import com.rmsftc.cmd1.cmd.CommandImpl
import com.rmsftc.utils.Clock
import com.rmsftc.utils.math.units.NumericalValue
import com.rmsftc.utils.math.units.basic.TimeUnit

/**
 * A scripted command for tests (the `TestBehaviorNode` of cmd1): returns
 * the given statuses in order, one per tick, then [false] forever
 * (or repeats the last result when [repeatLast] is true). Records lifecycle
 * calls so tests can assert start/loop/end counts and the end reason.
 */
class TestCommand(
    private val results: List<Boolean>,
    private val repeatLast: Boolean = false,
    vararg tokens: Any
) : CommandImpl() {
    var starts = 0
        private set
    var loops = 0
        private set
    var ends = 0
        private set
    var lastEndCondition: EndCondition? = null
        private set

    private var index = 0

    init {
        addRequirements(*tokens)
    }

    override fun start() {
        starts++
    }

    override fun loop() {
        loops++
    }

    override fun isRunning(): Boolean {
        if (index < results.size) {
            return results[index++]
        }
        return if (repeatLast && results.isNotEmpty()) results.last() else false
    }

    override fun end(endCondition: EndCondition) {
        ends++
        lastEndCondition = endCondition
    }
}

/** A command that runs forever (status always RUNNING). */
class RunForeverCommand(vararg tokens: Any) : CommandImpl() {
    var loops = 0
        private set
    var ends = 0
        private set
    var lastEndCondition: EndCondition? = null
        private set

    init {
        addRequirements(*tokens)
    }

    override fun start() {}
    override fun loop() {
        loops++
    }

    override fun isRunning(): Boolean = true

    override fun end(endCondition: EndCondition) {
        ends++
        lastEndCondition = endCondition
    }
}

/** A nanosecond clock tests can advance by hand (no sleeping). */
class FakeClock(var nanos: Long = 0) : Clock {
    override fun get(): NumericalValue<TimeUnit> = NumericalValue(nanos.toDouble(), TimeUnit.NANOSECOND)
    fun advance(durationNanos: Long) {
        nanos += durationNanos
    }

    fun advanceMs(millis: Long) {
        nanos += millis * 1_000_000L
    }
}
