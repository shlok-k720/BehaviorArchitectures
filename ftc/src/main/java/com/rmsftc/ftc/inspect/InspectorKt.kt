package com.rmsftc.ftc.inspect

import com.rmsftc.utils.ftc.dashboard.UtilDashboard

/**
 * Kotlin entry points for the live inspector. The Java API is
 * [Inspector] / [InspectorPage]; these are the spellings Kotlin code
 * expects:
 *
 * ```kotlin
 * val inspector = inspector {
 *     cmd1Scheduler(Scheduler.instance)
 *     stateMachine("intake", intakeMachine)
 *     watchBlackboard("shared", blackboard, "pose", "hasPollen")
 *     watchValue("battery") { batteryVoltage }
 * }
 * dashboard.addInspectorPage(inspector)
 * ```
 */

/** Builds an [Inspector] with a DSL block; starts empty, register what you use. */
fun inspector(block: Inspector.() -> Unit): Inspector = Inspector.create().apply(block)

/**
 * Builds an [Inspector] over the shared instances (see
 * [Inspector.defaults]), then applies [block] for your machines, trees,
 * agents, and watched blackboard keys.
 */
fun defaultInspector(block: Inspector.() -> Unit = {}): Inspector =
    Inspector.defaults().apply(block)

/** Adds the live inspector page for [inspector] to this dashboard. Returns the page. */
fun UtilDashboard.addInspectorPage(inspector: Inspector): InspectorPage {
    val page = InspectorPage(inspector)
    addPage(page)
    return page
}

/** Adds a live inspector page over the shared instances. Returns the page. */
fun UtilDashboard.addInspectorPage(): InspectorPage = addInspectorPage(Inspector.defaults())
