package net.bestia.zone.teleport.disturbance

import net.bestia.zone.battle.potency.Potency
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.movement.ecs.GroundHeight
import net.bestia.zone.world.SafeGround
import net.bestia.zone.world.stream.ChunkService
import org.springframework.stereotype.Service
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToLong
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Where a spell that reaches a far place really opens: somewhere in a disc around the aimed spot whose size comes
 * from the cast's Potency against the [Disturbance] of the reach, see [Potency.driftMetres]. On the tick.
 */
@Service
class FarLanding(
  private val disturbance: Disturbance,
  private val chunkService: ChunkService,
  private val groundHeight: GroundHeight,
  private val safeGround: SafeGround,
) {

  internal var random: Random = Random.Default

  /** Where it opened, on the ground, and how far that is off the aimed spot. */
  data class Landing(val at: Vec3L, val offMetres: Double)

  /**
   * @param limitMetres what the drift levels off at, however badly the cast falls short
   * @param dryOnly whether a body must be able to stand there; with no dry spot found it opens on target
   */
  fun land(from: Vec3L, aimedAt: Vec3L, potency: Int, limitMetres: Double, dryOnly: Boolean): Landing {
    val drift = Potency.driftMetres(potency, disturbance.between(from, aimedAt), limitMetres)
    if (drift <= 0.0) return Landing(aimedAt, 0.0)

    repeat(if (dryOnly) DRY_TRIES else 1) {
      val spot = drifted(aimedAt, drift)
      if (!dryOnly || safeGround.isDry(spot.x, spot.y)) {
        val off = hypot((spot.x - aimedAt.x).toDouble(), (spot.y - aimedAt.y).toDouble()) * chunkService.config.voxelSize
        return Landing(onTheGround(spot), off)
      }
    }

    return Landing(aimedAt, 0.0)
  }

  /** Anywhere in the disc of [driftMetres] around [aimedAt], evenly. */
  private fun drifted(aimedAt: Vec3L, driftMetres: Double): Vec3L {
    val units = driftMetres * sqrt(random.nextDouble()) / chunkService.config.voxelSize
    val angle = random.nextDouble() * 2 * Math.PI

    return Vec3L(aimedAt.x + (units * cos(angle)).roundToLong(), aimedAt.y + (units * sin(angle)).roundToLong(), aimedAt.z)
  }

  /** A map spot or a drift carries no known height: start from the surface there. */
  fun onTheGround(at: Vec3L): Vec3L {
    val surface = chunkService.surfaceElevationAt(at.x, at.y)?.let { chunkService.config.voxelZOf(it).toLong() } ?: at.z
    val z = groundHeight.standingZAt(Vec3L(at.x, at.y, surface)) ?: surface

    return Vec3L(at.x, at.y, z)
  }

  private companion object {
    /** Over land nearly every try is dry; this many all wet means a mark on a small island or the shore. */
    const val DRY_TRIES = 12
  }
}
