package net.bestia.zone.battle

import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.util.EntityId
import net.bestia.zone.world.WorldService
import org.springframework.stereotype.Component
import java.util.concurrent.ConcurrentHashMap

/**
 * The fields of the standing ward stones, see the Protected Zones on the PvP page. Order and guild sites stay out
 * of them, and so do war zones. Fed at boot; a stone leaves when its entity is destroyed.
 */
@Component
class ProtectedZones(
  private val worldService: WorldService,
) {

  private val stones = ConcurrentHashMap<EntityId, Vec3L>()

  fun onStoneRaised(stone: EntityId, at: Vec3L) {
    stones[stone] = at
  }

  fun onEntityDestroyed(entity: EntityId) {
    stones.remove(entity)
  }

  /** [at] in voxels. Height is ignored, as the ward itself ignores it. */
  fun covers(at: Vec3L): Boolean {
    val radius = FIELD_RADIUS_METRES / worldService.config.voxelSize

    return stones.values.any { stone ->
      val dx = (at.x - stone.x).toDouble()
      val dy = (at.y - stone.y).toDouble()
      dx * dx + dy * dy <= radius * radius
    }
  }

  companion object {
    const val FIELD_RADIUS_METRES = 3_500L
  }
}
