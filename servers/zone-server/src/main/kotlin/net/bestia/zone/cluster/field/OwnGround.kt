package net.bestia.zone.cluster.field

import net.bestia.zone.cluster.OwnedCells
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.world.WorldService
import org.springframework.stereotype.Component

/** Whether this node simulates a place given in metres, as the fields of the world count. */
@Component
class OwnGround(
  private val owned: OwnedCells,
  private val worldService: WorldService,
) {

  fun isWholeWorld(): Boolean {
    return owned.ownsTheWholeWorld()
  }

  fun has(x: Double, y: Double): Boolean {
    if (owned.ownsTheWholeWorld()) return true
    val voxel = worldService.config.voxelSize

    return owned.owns(Vec3L((x / voxel).toLong(), (y / voxel).toLong(), 0))
  }
}
