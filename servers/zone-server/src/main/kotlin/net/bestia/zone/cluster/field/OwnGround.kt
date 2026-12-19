package net.bestia.zone.cluster.field

import net.bestia.zone.world.GroundOfThisNode
import net.bestia.zone.cluster.CellTable
import net.bestia.zone.cluster.WorldCells
import net.bestia.zone.cluster.OwnedCells
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.world.WorldService
import org.springframework.stereotype.Component

/** Whether this node simulates a place given in metres, as the fields of the world count. */
@Component
class OwnGround(
  private val owned: OwnedCells,
  private val worldService: WorldService,
  private val cells: CellTable,
  private val worldCells: WorldCells,
) : GroundOfThisNode {

  fun isWholeWorld(): Boolean {
    return owned.ownsTheWholeWorld()
  }

  /** The node that simulates [at], or null while the cell table names none. */
  fun ownerOf(at: Vec3L): Int? {
    return cells.ownerOf(worldCells.of(at))
  }

  override fun has(at: Vec3L): Boolean {
    return owned.owns(at)
  }

  fun has(x: Double, y: Double): Boolean {
    if (owned.ownsTheWholeWorld()) return true
    val voxel = worldService.config.voxelSize

    return owned.owns(Vec3L((x / voxel).toLong(), (y / voxel).toLong(), 0))
  }
}
