package net.bestia.zone.faction.temple

import net.bestia.zone.ecs.core.Component

/** One of the people serving the temple named by the structure row of its site. */
data class TempleNpc(val siteStructureId: Long, val role: Role) : Component {

  /** Each stands at an offset from the Cornerstone, in tiles: beside the temple, not inside its walls. */
  enum class Role(val species: String, val offsetX: Long, val offsetY: Long) {
    PRIEST("temple_priest", 6, -2),
  }
}
