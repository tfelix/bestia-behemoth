package net.bestia.zone.ai.core.state

/** One fact of a [Blackboard] with the name of its key, for a memory that moves to another node. */
class RememberedFact(val name: String, val value: Any?, val remainingTime: Float)
