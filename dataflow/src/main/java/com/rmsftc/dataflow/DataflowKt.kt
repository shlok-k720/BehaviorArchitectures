package com.rmsftc.dataflow

/**
 * Kotlin layer for dataflow: factories and operators that read like
 * Kotlin instead of Java. The Java API (Nodes.doubleSource etc.) is
 * unchanged; these delegate to it.
 *
 * ```
 * val distance = node { vision.distanceToGoal() }
 * val smooth = distance.lowPass(0.3)
 * val ready = speed.within(smooth, 50.0).debounce(100)
 * ```
 */

/** A DoubleNode reading [supplier] each tick. */
fun node(supplier: () -> Double): DoubleNode = Nodes.doubleSource(supplier)

/** A BooleanNode reading [supplier] each tick. */
fun booleanNode(supplier: () -> Boolean): BooleanNode = Nodes.booleanSource(supplier)

/** A constant DoubleNode. */
fun constantNode(value: Double): DoubleNode = DoubleNode.constant(value)

/** A DoubleNode on [runtime] reading [supplier] each tick (isolated graph). */
fun node(runtime: IDataflowRuntime, supplier: () -> Double): DoubleNode =
    Nodes.doubleSource(runtime, supplier)

/** A BooleanNode on [runtime] reading [supplier] each tick (isolated graph). */
fun booleanNode(runtime: IDataflowRuntime, supplier: () -> Boolean): BooleanNode =
    Nodes.booleanSource(runtime, supplier)

/** A constant DoubleNode on [runtime]. */
fun constantNode(runtime: IDataflowRuntime, value: Double): DoubleNode =
    DoubleNode.constant(runtime, value)

/** Current value, computing if needed this tick. */
val DoubleNode.value: Double get() = asDouble

/** Current value, computing if needed this tick. */
val BooleanNode.value: Boolean get() = asBoolean

// plus/minus/times members already work as Kotlin operators (a + b).
operator fun DoubleNode.unaryMinus(): DoubleNode = mapDouble { -it }

infix fun BooleanNode.and(other: BooleanNode): BooleanNode = and(other)
infix fun BooleanNode.or(other: BooleanNode): BooleanNode = or(other)
operator fun BooleanNode.not(): BooleanNode = negate()
