package net.bestia.zone.postal.parcel

import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.navigation.NavigationService
import net.bestia.zone.navigation.graph.MacroGraphService
import net.bestia.zone.navigation.graph.RuntimeNavGraph
import net.bestia.zone.postal.office.PostOffices
import org.springframework.stereotype.Service
import java.util.BitSet

/**
 * How far the coach drives between two post offices, in kilometres. Along the roads where it can; every metre off
 * them counts double, as the postal page of the design docs says. A road broken now is counted round.
 */
@Service
class RoadDistance(
  private val world: WorldView,
  private val offices: PostOffices,
  private val navigation: NavigationService,
  private val macroGraph: MacroGraphService,
) {

  /** The coach's way between two offices, and the road edges it takes, so a change to one of them can be noticed. */
  data class Road(val km: Double, val edges: List<Int>)

  /** What a measurement needs of the world: both doorsteps, the graph, which never changes, and what is broken now. */
  private class Journey(val from: Vec3L, val to: Vec3L, val graph: RuntimeNavGraph, val blockedEdges: BitSet)

  /** Null when either office does not exist. Call it off the tick: the search is long, only its input is leased. */
  fun km(fromOffice: Int, toOffice: Int): Double? = road(fromOffice, toOffice)?.km

  fun road(fromOffice: Int, toOffice: Int): Road? {
    val journey = world.read { journeyBetween(fromOffice, toOffice) } ?: return null
    if (fromOffice == toOffice) return Road(0.0, emptyList())

    val from = journey.from
    val to = journey.to
    val graph = journey.graph
    val straight = Road(OFF_ROAD_FACTOR * from.distance(to) / METRES_PER_KM, emptyList())
    if (graph.isEmpty) return straight

    val course = navigation.planCourse(from, to, COACH_PROFILE, isBlocked = journey.blockedEdges::get)
    if (course == null || course.edges.isEmpty()) return straight

    val edges = course.edges.map { graph.edges[it] }
    val onGraph = edges.sumOf { if (it.isMadeSurface) it.lengthMetres else OFF_ROAD_FACTOR * it.lengthMetres }

    // The legs onto and off the graph are open country. A course lists the nodes each edge reaches, so the
    // first node is the far end of the first edge's.
    val firstNode = edges.first().other(course.nodes.first())
    val entry = from.distance(graph.nodePositions[firstNode])
    val exit = graph.nodePositions[course.nodes.last()].distance(to)

    return Road((onGraph + OFF_ROAD_FACTOR * (entry + exit)) / METRES_PER_KM, course.edges)
  }

  private fun journeyBetween(fromOffice: Int, toOffice: Int): Journey? {
    val from = offices.doorOf(fromOffice) ?: return null
    val to = offices.doorOf(toOffice) ?: return null

    // Loading changes the service, so it must not be left to the search outside the lease.
    macroGraph.ensureLoaded()
    val graph = macroGraph.graph
    val blockedEdges = BitSet(graph.edges.size)
    for (edge in graph.edges.indices) {
      if (macroGraph.isBlocked(edge)) blockedEdges.set(edge)
    }

    return Journey(from, to, graph, blockedEdges)
  }

  private companion object {
    /** `movement/merchant-cart.yml`: roads or nothing, and turned back by a footbridge. */
    const val COACH_PROFILE = "merchant_cart"

    const val OFF_ROAD_FACTOR = 2.0
    const val METRES_PER_KM = 1000.0
  }
}
