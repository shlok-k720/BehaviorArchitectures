package com.rmsftc.cmd2.scheduler

internal object InstanceHolder {
    @JvmStatic
    var schedulerInstance: Scheduler? = null
        get() {
            if (field == null) {
                field = CommandScheduler()
            }
            return field
        }
}