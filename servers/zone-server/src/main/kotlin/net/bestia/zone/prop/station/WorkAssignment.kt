package net.bestia.zone.prop.station

import net.bestia.zone.ecs.core.Component
import net.bestia.zone.geometry.Vec3L

/**
 * Whoever has this works at the structure [structureId] at [position]: a bestia set to it, or a master at one of
 * their own stations. A bestia's AI keeps it there: home is the station for as long as this is on, also after the
 * player had control of it.
 */
class WorkAssignment(
  val structureId: Long,
  val position: Vec3L,

  /** The wander radius a bestia had before, for when the work ends. Null for a master, who has none. */
  val formerWanderRadius: Long? = null,
) : Component
