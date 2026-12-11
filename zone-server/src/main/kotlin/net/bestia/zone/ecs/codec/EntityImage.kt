package net.bestia.zone.ecs.codec

import net.bestia.zone.util.EntityId

/**
 * An entity as it travels to another node.
 *
 * @param components the bytes of each component that is carried as it is
 * @param luggage per class name of a [PackedForHandover] component, the bytes its porter packed
 * @param leftBehind class names of the components that stayed, for the log of whoever sent it
 */
class EntityImage(
  val id: EntityId,
  val components: List<ByteArray>,
  val luggage: Map<String, ByteArray>,
  val leftBehind: List<String>,
)
