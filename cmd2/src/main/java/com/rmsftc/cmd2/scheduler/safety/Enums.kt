package com.rmsftc.cmd2.scheduler.safety

//ported from v1 todo copy javadoc

enum class BlockedBehavior { CANCEL, QUEUE }
enum class ScheduleResult { SCHEDULED, ALREADY_RUNNING, BLOCKED_BY_HIGHER_PRIORITY, REJECTED_BY_RUNNING_COMMAND, REJECTED_WHILE_DISABLED, QUEUED }
enum class InterruptionBehavior { CANCEL_INCOMING, CANCEL_SELF, IGNORE_INCOMING } //wut is ignore incoming
enum class EndCondition { NATURALLY, INTERRUPTED }