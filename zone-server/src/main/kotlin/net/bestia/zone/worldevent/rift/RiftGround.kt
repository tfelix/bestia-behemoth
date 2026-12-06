package net.bestia.zone.worldevent.rift

import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.world.WorldService
import net.bestia.zone.world.stream.ChunkCoords
import net.bestia.zone.world.stream.ChunkService
import org.springframework.stereotype.Component

/** The voxel a rift's gate or seal stone stands on, from the rift's centre in metres. */
@Component
class RiftGround(
  private val chunks: ChunkService,
  private val worldService: WorldService,
) {

  /** Null where the ground is not known. */
  fun at(xMetres: Double, yMetres: Double): Vec3L? {
    val config = worldService.config
    val voxelX = Math.floor(xMetres / config.voxelSize).toLong()
    val voxelY = Math.floor(yMetres / config.voxelSize).toLong()
    val elevation = chunks.surfaceElevationAt(voxelX, voxelY) ?: return null

    return Vec3L(voxelX, voxelY, ChunkCoords.standingZ(config, elevation))
  }
}
