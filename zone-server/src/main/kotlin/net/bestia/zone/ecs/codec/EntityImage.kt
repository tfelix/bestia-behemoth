package net.bestia.zone.ecs.codec

import net.bestia.zone.util.EntityId

/**
 * An entity as it travels to another node: its id and the bytes of each component that is carried.
 *
 * @param leftBehind class names of the components that stayed, for the log of whoever sent it
 */
class EntityImage(val id: EntityId, val components: List<ByteArray>, val leftBehind: List<String>)
