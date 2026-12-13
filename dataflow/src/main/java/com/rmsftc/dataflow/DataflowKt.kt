package com.rmsftc.dataflow

/**
 * Kotlin layer for dataflow: factories and operators that read like
 * Kotlin instead of Java. The Java API (Nodes.doubleSource etc.) is
 * unchanged; these delegate to it.
 *
 * ```kotlin
 * val distance = node { vision.distanceToGoal() }
 * val smooth = distance.lowPass(0.3)
 * val ready = speed.within(smooth, 50.0).debounce(100)
 * val ticks = intNode { motor.currentPosition }
 * val scaled = 0.1 + power          // scalar on the left works too
 * power.onChange { telemetry.addData("power", it) }
 * ```
 */

// ---- factories ----

/** A DoubleNode reading [supplier] each tick. */
fun node(supplier: () -> Double): DoubleNode = Nodes.doubleSource(supplier)

/** A BooleanNode reading [supplier] each tick. */
fun booleanNode(supplier: () -> Boolean): BooleanNode = Nodes.booleanSource(supplier)

/** An IntNode reading [supplier] each tick. */
fun intNode(supplier: () -> Int): IntNode = Nodes.intSource(supplier)

/** A LongNode reading [supplier] each tick. */
fun longNode(supplier: () -> Long): LongNode = Nodes.longSource(supplier)

/** A constant DoubleNode. */
fun constantNode(value: Double): DoubleNode = DoubleNode.constant(value)

/** A constant BooleanNode. */
fun constantNode(value: Boolean): BooleanNode = BooleanNode.constant(value)

/** A constant IntNode. */
fun constantNode(value: Int): IntNode = IntNode.constant(value)

/** A constant LongNode. */
fun constantNode(value: Long): LongNode = LongNode.constant(value)

/** A DoubleNode on [runtime] reading [supplier] each tick (isolated graph). */
fun node(runtime: IDataflowRuntime, supplier: () -> Double): DoubleNode =
    Nodes.doubleSource(runtime, supplier)

/** A BooleanNode on [runtime] reading [supplier] each tick (isolated graph). */
fun booleanNode(runtime: IDataflowRuntime, supplier: () -> Boolean): BooleanNode =
    Nodes.booleanSource(runtime, supplier)

/** An IntNode on [runtime] reading [supplier] each tick (isolated graph). */
fun intNode(runtime: IDataflowRuntime, supplier: () -> Int): IntNode =
    Nodes.intSource(runtime, supplier)

/** A LongNode on [runtime] reading [supplier] each tick (isolated graph). */
fun longNode(runtime: IDataflowRuntime, supplier: () -> Long): LongNode =
    Nodes.longSource(runtime, supplier)

/** A constant DoubleNode on [runtime]. */
fun constantNode(runtime: IDataflowRuntime, value: Double): DoubleNode =
    DoubleNode.constant(runtime, value)

/** A constant BooleanNode on [runtime]. */
fun constantNode(runtime: IDataflowRuntime, value: Boolean): BooleanNode =
    BooleanNode.constant(runtime, value)

/** A constant IntNode on [runtime]. */
fun constantNode(runtime: IDataflowRuntime, value: Int): IntNode =
    IntNode.constant(runtime, value)

/** A constant LongNode on [runtime]. */
fun constantNode(runtime: IDataflowRuntime, value: Long): LongNode =
    LongNode.constant(runtime, value)

/** True only while every given node is true; see [BooleanNode.all]. */
fun allOf(vararg nodes: BooleanNode): BooleanNode = BooleanNode.all(*nodes)

/** True while at least one given node is true; see [BooleanNode.any]. */
fun anyOf(vararg nodes: BooleanNode): BooleanNode = BooleanNode.any(*nodes)

// ---- values ----

/** Current value, computing if needed this tick. */
val DoubleNode.value: Double get() = asDouble

/** Current value, computing if needed this tick. */
val BooleanNode.value: Boolean get() = asBoolean

/** Current value, computing if needed this tick. */
val IntNode.value: Int get() = asInt

/** Current value, computing if needed this tick. */
val LongNode.value: Long get() = asLong

/**
 * Calls [consumer] during `tick()` whenever the value changes, and
 * returns the same node type for chaining. (The Java member
 * `onChange(Consumer)` is what actually runs; this extension exists
 * so the call reads as Kotlin and keeps the primitive node type.)
 */
fun <T, N : Node<T>> N.onChange(consumer: (T) -> Unit): N {
    subscribe { value -> consumer(value) }
    return this
}

// ---- operators ----
// Member plus/minus/times/div (node and scalar forms) already work as
// Kotlin operators (a + b, a + 0.1, a / TICKS). These add the
// scalar-on-the-left forms: 0.1 + node, 2.0 * node, TICKS / node.

operator fun Double.plus(node: DoubleNode): DoubleNode = node.plus(this)
operator fun Double.minus(node: DoubleNode): DoubleNode = node.negate().plus(this)
operator fun Double.times(node: DoubleNode): DoubleNode = node.times(this)
operator fun Double.div(node: DoubleNode): DoubleNode =
    DoubleNode.constant(node.runtime(), this).div(node)

operator fun Int.plus(node: IntNode): IntNode = node.plus(this)
operator fun Int.minus(node: IntNode): IntNode = node.negate().plus(this)
operator fun Int.times(node: IntNode): IntNode = node.times(this)
operator fun Int.div(node: IntNode): IntNode =
    IntNode.constant(node.runtime(), this).div(node)

operator fun Long.plus(node: LongNode): LongNode = node.plus(this)
operator fun Long.minus(node: LongNode): LongNode = node.negate().plus(this)
operator fun Long.times(node: LongNode): LongNode = node.times(this)
operator fun Long.div(node: LongNode): LongNode =
    LongNode.constant(node.runtime(), this).div(node)

operator fun DoubleNode.unaryMinus(): DoubleNode = negate()
operator fun IntNode.unaryMinus(): IntNode = negate()
operator fun LongNode.unaryMinus(): LongNode = negate()

infix fun BooleanNode.and(other: BooleanNode): BooleanNode = and(other)
infix fun BooleanNode.or(other: BooleanNode): BooleanNode = or(other)
infix fun BooleanNode.xor(other: BooleanNode): BooleanNode = xor(other)
operator fun BooleanNode.not(): BooleanNode = negate()
