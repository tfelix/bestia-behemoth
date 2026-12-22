package net.bestia.zone.wanderer

import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.navigation.NavigationService
import net.bestia.zone.navigation.region.RegionGrid
import org.springframework.stereotype.Component
import kotlin.math.abs

/**
 * Lays the whole way from one stop to the next before a company sets out, because where it is between them has
 * to follow from the time alone. Surveys the ground, which takes up to seconds: off the tick only.
 */
@Component
class WandererRoads(
  private val grid: RegionGrid,
  private val navigation: NavigationService,
) {

  /** The way, or null when there is none on foot. */
  fun between(from: WanderRoute.Point, to: WanderRoute.Point): WanderRoute? {
    if (isWithinOneSearch(from, to)) {
      val points = overGround(from, to) ?: return null
      return WanderRoute(listOf(from) + points)
    }

    val course = navigation.planCourse(flat(from), flat(to), profileId = null, COURSE_ENTRIES) { false } ?: return null
    if (course.nodes.isEmpty()) return WanderRoute(listOf(from, to))

    val roads = course.nodes.zip(course.edges).flatMap { (node, edge) ->
      (navigation.bendsTowards(edge, node) + navigation.nodePosition(node)).map { WanderRoute.Point(it.x, it.y) }
    }
    val onto = shortWay(from, roads.first()) ?: return null
    val offTo = shortWay(roads.last(), to) ?: return null

    return WanderRoute(listOf(from) + onto + roads.drop(1) + offTo)
  }

  /** The end of a road can lie beyond one search too; then it is walked straight, as a journey does. */
  private fun shortWay(from: WanderRoute.Point, to: WanderRoute.Point): List<WanderRoute.Point>? {
    return if (isWithinOneSearch(from, to)) overGround(from, to) else listOf(to)
  }

  private fun overGround(from: WanderRoute.Point, to: WanderRoute.Point): List<WanderRoute.Point>? {
    return when (val way = grid.wayBetween(flat(from), flat(to))) {
      is RegionGrid.Way.Found -> way.points.map { WanderRoute.Point(it.x, it.y) }
      RegionGrid.Way.None -> null
      RegionGrid.Way.Unknown, RegionGrid.Way.Pending -> listOf(to)
    }
  }

  private fun isWithinOneSearch(from: WanderRoute.Point, to: WanderRoute.Point): Boolean {
    return abs(from.x - to.x) <= SEARCH_SPAN && abs(from.y - to.y) <= SEARCH_SPAN
  }

  private fun flat(point: WanderRoute.Point): Vec3L {
    return Vec3L(point.x, point.y, 0)
  }

  private companion object {
    /** Half of what a player's journey searches at once: nobody waits here, but it is one thread's work. */
    const val SEARCH_SPAN = 8_000L
    const val COURSE_ENTRIES = 4
  }
}
