package net.bestia.zone.ecs.codec

import net.bestia.zone.ecs.core.Component
import net.bestia.zone.ecs.core.World
import net.bestia.zone.util.EntityId
import kotlin.reflect.KClass

/** Takes a [PackedForHandover] component across: packs it on the node it leaves, builds it where it arrives. */
interface ComponentPorter<T : Component> {
  val type: KClass<T>

  /** A value of the component's [PackedForHandover.luggage] class. */
  fun pack(component: T): Any

  /** On the tick of the new node, after every plain component is on the entity. */
  fun unpack(world: World, id: EntityId, luggage: Any)
}
