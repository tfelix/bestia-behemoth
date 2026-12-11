package net.bestia.zone.ai.ecs

/** A remembered fact on its way to another node, its value already as bytes. */
class CarriedFact(val name: String, val value: ByteArray, val remainingTime: Float)
