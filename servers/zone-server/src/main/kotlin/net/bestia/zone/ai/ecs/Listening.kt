package net.bestia.zone.ai.ecs

import net.bestia.zone.ecs.codec.NotHandedOver
import net.bestia.zone.ecs.core.Component
import net.bestia.zone.util.EntityId

/** On somebody who is being talked to. Its AI decides and does nothing meanwhile, and then carries on where it was. */
@NotHandedOver("The talk is with a player of this node. On the other one it simply walks on.")
class Listening : Component {

  /** Who talks to it, with the seconds left until it stops waiting for their next word. */
  val patience = HashMap<EntityId, Float>()
}
