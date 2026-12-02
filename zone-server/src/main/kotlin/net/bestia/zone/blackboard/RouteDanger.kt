package net.bestia.zone.blackboard

import net.bestia.zone.postal.office.PostOffices
import net.bestia.zone.postal.parcel.TownRoads
import net.bestia.zone.spawn.ecs.ambient.AmbientSiteResolver
import org.springframework.stereotype.Component
import java.time.Duration
import kotlin.math.ceil
import kotlin.math.max

/**
 * How long and how dangerous the way between two towns is, for the commissions that cross it. See "Danger and
 * effort" on the questing page of the design docs. Off the tick.
 */
@Component
class RouteDanger(
  private val roads: TownRoads,
  private val offices: PostOffices,
  private val sites: AmbientSiteResolver,
) {

  /**
   * @property km along the roads, as the post's coach counts it
   * @property dangerLevel the highest level the wild bestias between the two towns may have: the CDL
   */
  data class Route(val km: Double, val dangerLevel: Int) {

    /** How long a master on foot takes, at the base walking speed. */
    val walkingTime: Duration
      get() = Duration.ofSeconds(ceil(km * METRES_PER_KM / WALKING_METRES_PER_SECOND).toLong())
  }

  /** Null when either town has no post office to measure from. The road length comes from the kept table. */
  fun between(fromSettlement: Int, toSettlement: Int): Route? {
    val from = offices.doorOf(fromSettlement) ?: return null
    val to = offices.doorOf(toSettlement) ?: return null
    val km = roads.km(fromSettlement, toSettlement) ?: return null

    return Route(km, highestLevelBetween(from.x.toDouble(), from.y.toDouble(), to.x.toDouble(), to.y.toDouble()))
  }

  /**
   * Samples the country on the straight line between the towns. The road may bend away from it, but it runs through
   * the same land, and the line needs no path search.
   */
  private fun highestLevelBetween(fromX: Double, fromY: Double, toX: Double, toY: Double): Int {
    val length = Math.hypot(toX - fromX, toY - fromY)
    val steps = max(1, ceil(length / SAMPLE_METRES).toInt())

    return (0..steps).maxOf { step ->
      val t = step.toDouble() / steps
      sites.levelsAt(fromX + (toX - fromX) * t, fromY + (toY - fromY) * t).last
    }
  }

  private companion object {
    const val METRES_PER_KM = 1000.0
    const val SAMPLE_METRES = 250.0

    /** `MoveSystem`: a master walks 4 m/s. */
    const val WALKING_METRES_PER_SECOND = 4.0
  }
}
