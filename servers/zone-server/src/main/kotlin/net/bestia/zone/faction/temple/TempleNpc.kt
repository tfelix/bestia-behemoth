package net.bestia.zone.faction.temple

import net.bestia.zone.ecs.core.Component
import net.bestia.zone.geometry.Vec3L

/** One of the people serving the temple named by the structure row of its site. */
data class TempleNpc(val siteStructureId: Long, val role: Role) : Component {

  /** Each stands at an offset from the Cornerstone, in tiles: beside the temple, not inside its walls. */
  enum class Role(val species: String, val offsetX: Long, val offsetY: Long) {
    PRIEST("temple_priest", 6, -2),
    QUARTERMASTER("temple_quartermaster", 6, 2);

    fun standingAt(temple: Temple): Vec3L {
      return Vec3L(temple.at.x + offsetX, temple.at.y + offsetY, temple.at.z)
    }
  }
}
