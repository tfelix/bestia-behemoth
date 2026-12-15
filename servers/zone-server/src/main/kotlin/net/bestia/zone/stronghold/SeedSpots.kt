package net.bestia.zone.stronghold

import net.bestia.zone.geometry.CellSet
import net.bestia.zone.cluster.OwnedCells
import net.bestia.worldgen.stronghold.EmpyriteSeed
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.world.WorldService
import net.bestia.zone.world.stream.ChunkCoords
import org.springframework.stereotype.Component

/** Where on the ground a seed's sprout or Empyrite stands. */
@Component
class SeedSpots(
  private val worldService: WorldService,
  private val ownedCells: OwnedCells,
) {

  /** Whether this node simulates the seed's ground, and with it the Stronghold that stands on the seed. */
  fun isOwned(seed: EmpyriteSeed): Boolean {
    return ownedCells.owns(standingAt(seed))
  }

  /** Whether the seed stands in [cells], for loading and unloading them while the world runs. */
  fun standsIn(seed: EmpyriteSeed, cells: CellSet): Boolean {
    return ownedCells.owns(standingAt(seed), cells)
  }

  /**
   * A first guess from the heightfield; `ChunkStreamSystem.groundNewcomers` stands it on the real column. The
   * offsets in metres place something beside the seed, such as its steward.
   */
  fun standingAt(seed: EmpyriteSeed, offsetXMetres: Double = 0.0, offsetYMetres: Double = 0.0): Vec3L {
    val generated = worldService.generated
    val voxel = generated.config.voxelSize
    val x = seed.x + offsetXMetres
    val y = seed.y + offsetYMetres
    val ground = generated.base.heightAt(x, y)

    return Vec3L((x / voxel).toLong(), (y / voxel).toLong(), ChunkCoords.standingZ(generated.config, ground))
  }
}
