package net.bestia.zone.world.settlement

import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.world.stream.ChunkCoords
import net.bestia.zone.world.stream.ChunkService
import org.springframework.stereotype.Component
import kotlin.math.roundToLong

/**
 * A standing spot just outside a building's door, for something placed at every boot like a quest board or a
 * dealer. [asideMetres] picks the side, so two things at one door do not stand on each other.
 */
@Component
class DoorSpots(
  private val chunks: ChunkService,
) {

  fun besideDoor(building: SettlementSite.Building, asideMetres: Double): Vec3L? {
    val outward = (building.door - building.centre).normalized()
    val spot = building.door + outward * STEP_OUT_METRES + outward.perpendicular() * asideMetres

    val config = chunks.config
    val x = (spot.x / config.voxelSize).roundToLong()
    val y = (spot.y / config.voxelSize).roundToLong()
    val ground = chunks.surfaceElevationAt(x, y) ?: return null

    return Vec3L(x, y, ChunkCoords.standingZ(config, ground))
  }

  private companion object {
    /** Clear of the doorstep, so nothing blocks the door or the path to it. */
    const val STEP_OUT_METRES = 1.5
  }
}
