package net.bestia.zone.structure

import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.world.stream.ChunkCoords
import net.bestia.zone.world.stream.ChunkService
import org.springframework.stereotype.Service
import kotlin.math.ceil

/**
 * The world's answer to [Roofs]. Built pieces are cells of their own rather than voxels, so a player's roof and a
 * cave ceiling are two lookups. Tick thread only, like [ChunkService].
 */
@Service
class RoofQuery(
  private val chunkService: ChunkService,
  private val structures: StructureCollision,
) : Roofs {

  override fun isRoofedAt(at: Vec3L): Boolean {
    if (!chunkService.isReady) return false
    val reach = ceil(Roofs.REACH_METRES / chunkService.config.voxelSize).toInt()

    return structures.hasPieceOverhead(at, reach) || hasTerrainOverhead(at, reach)
  }

  /**
   * From the column summary, which knows the top gap of each column without reading voxels. A chunk whose
   * summary is still with a worker counts as open sky until it arrives.
   */
  private fun hasTerrainOverhead(at: Vec3L, reach: Int): Boolean {
    val local = ChunkCoords.localise(chunkService.config, at.x, at.y, at.z) ?: return false
    val summary = chunkService.summaryIfKnown(chunkService.normalise(local.chunk)) ?: return false
    // Mid-voxel, so a floor voxel that is only partly filled still counts as under the feet.
    val feet = local.localZ + 0.5
    val ceiling = summary.voidCeilingHeightAt(local.localX, local.localY)

    return summary.isShelteredAt(local.localX, local.localY, feet) && ceiling - local.localZ <= reach
  }
}
