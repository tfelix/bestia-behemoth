package net.bestia.zone.ai.domain.bestia

import net.bestia.zone.ai.core.state.Blackboard
import net.bestia.zone.geometry.Vec3L

/** Where a bestia lives and works while its orders name no place. */
object HomeGround {

  /**
   * Makes [at] its home. Its work areas move there too and what it saw in the old ones is forgotten, or it would walk
   * back for it. Areas its orders name stay where their place is.
   */
  fun settle(memory: Blackboard, at: Vec3L) {
    memory.set(BestiaDomain.HOME_POSITION, at, Blackboard.PERMANENT)
    if (memory.contains(BestiaDomain.AREA_PLACE_ID)) return

    BestiaDomain.WORK_AREAS.forEach { key ->
      memory.get(key)?.let { memory.set(key, WorkArea(at, it.radius), Blackboard.PERMANENT) }
    }
    BestiaDomain.SEEN_IN_WORK_AREAS.forEach(memory::remove)
  }
}
