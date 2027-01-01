package net.bestia.zone.navigation.local

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.navigation.NavigationConfig
import net.bestia.zone.navigation.NavigationMetrics
import net.bestia.zone.navigation.graph.AStar
import org.springframework.stereotype.Service
import kotlin.math.abs

/**
 * Short, accurate paths over the ground as it actually is.
 *
 * This is the tier that answers "walk over there" for everything an NPC does within sight of itself -
 * wandering, closing on a target, backing away from one - and it is also what turns each leg of a long
 * journey into real steps as the traveller reaches it.
 *
 * ### The budget is not optional
 *
 * Every search asks [LocalWalkQuery] about columns, which reads derived walkability tiles. A tile that is not
 * resident would have to be built from voxels - half a megabyte decoded - so [LocalWalkQuery.isResident]
 * makes the pathfinder treat absent ground as impassable rather than pay to find out. That bounds the cost of
 * one search; [NavigationConfig.localExpansionsPerTick] bounds what all searches of a tick cost together, because
 * a pack of NPCs whose paths all run out on the same tick would otherwise each start one.
 *
 * A refused search is not a failure the caller has to handle specially: the entity keeps walking whatever
 * path it already had, and asks again next tick. Movement degrades to slightly stale rather than stopping.
 */
@Service
class LocalPathfindingService(
  private val walkQuery: LocalWalkQuery,
  private val config: NavigationConfig,
  private val metrics: NavigationMetrics = NavigationMetrics(),
) {

  /** Columns expanded, see [NavigationConfig.localExpansionsPerTick]. */
  private var spentThisTick = 0

  /** Called once per tick by [net.bestia.zone.navigation.graph.MacroGraphMaintenanceSystem]. */
  fun resetBudget() {
    metrics.localBudgetSpent(spentThisTick)
    spentThisTick = 0
  }

  /**
   * A walkable path from [from] to [to], excluding the starting column, or null.
   *
   * Null covers three different situations on purpose, because no caller wants to tell them apart: there is
   * no route, the route is longer than this tier should be asked about, or the tick's budget is spent. All
   * three mean "keep doing what you were doing".
   */
  fun path(from: Vec3L, to: Vec3L, isChase: Boolean = false): List<Vec3L>? {
    if (isSameSpot(from, to)) return null
    val reserved = if (isChase) 0 else config.localExpansionsReservedForChase
    if (spentThisTick >= config.localExpansionsPerTick - reserved) {
      metrics.local(NavigationMetrics.Local.REFUSED_BUDGET)
      return null
    }

    // Refused before the budget is charged: a target on the far side of the world is a caller mistake or a
    // job for the macro tier, and either way expanding a few thousand columns to discover that is waste.
    if (!isWithinSpan(from, to)) {
      metrics.local(NavigationMetrics.Local.TOO_FAR)
      return null
    }

    // Not charged either: finding out costs one lookup, and most creatures out of sight stand on ground that is
    // not loaded.
    val goal = groundAt(to) ?: return null

    val start = footingAt(from)
    val graph = graphFor(start, goal)
    val path = search(graph, start, goal)
    spentThisTick += graph.expanded

    return path
  }

  /**
   * [path] for a caller that keeps its own budget, so it neither spends nor is refused this tick's: travel
   * re-paths on a schedule of its own and must not starve creatures that only look around them.
   */
  fun pathOutsideBudget(from: Vec3L, to: Vec3L): List<Vec3L>? {
    if (isSameSpot(from, to)) return null
    if (!isWithinSpan(from, to)) return null

    val goal = groundAt(to) ?: return null
    val start = footingAt(from)

    return search(graphFor(start, goal), start, goal)
  }

  /** The floor at [aim]'s own height, or null where nobody can stand within a voxel of it. */
  fun floorNamedBy(aim: Vec3L): Long? {
    return walkQuery.surfaceAt(aim)?.takeIf { abs(it - aim.z) <= 1 }
  }

  private fun isSameSpot(from: Vec3L, to: Vec3L): Boolean {
    return from.x == to.x && from.y == to.y && !isStoreyApart(from.z, to.z)
  }

  private fun isWithinSpan(from: Vec3L, to: Vec3L): Boolean {
    return maxOf(Math.abs(to.x - from.x), Math.abs(to.y - from.y)) <= config.localSearchSpan
  }

  private fun groundAt(to: Vec3L): Vec3L? {
    val surface = walkQuery.surfaceAt(to)
    if (surface == null) metrics.local(NavigationMetrics.Local.GOAL_UNWALKABLE)

    return surface?.let { Vec3L(to.x, to.y, it) }
  }

  private fun footingAt(from: Vec3L): Vec3L {
    return walkQuery.surfaceAt(from)?.let { Vec3L(from.x, from.y, it) } ?: from
  }

  private fun graphFor(start: Vec3L, goal: Vec3L): LocalWalkGraph {
    return LocalWalkGraph(
      query = walkQuery,
      goal = goal,
      bounds = LocalWalkGraph.Bounds.around(start, goal, marginBetween(start, goal))
    )
  }

  private fun search(graph: LocalWalkGraph, start: Vec3L, goal: Vec3L): List<Vec3L>? {
    val path = metrics.searched { AStar.findPath(graph, start, goal, nodeLimit = config.localExpansionLimit) }
    // The first element is where the entity already is; `Path` is a queue of places still to go.
    val ahead = path?.drop(1)?.takeIf { it.isNotEmpty() }

    metrics.local(if (ahead == null) NavigationMetrics.Local.NO_ROUTE else NavigationMetrics.Local.FOUND)
    return ahead
  }

  /** The stairs to another storey may be at the far end of the house, behind both ends of the way. */
  private fun marginBetween(start: Vec3L, goal: Vec3L): Long {
    return if (isStoreyApart(start.z, goal.z)) maxOf(config.localSearchMargin, STAIRS_MARGIN) else config.localSearchMargin
  }

  /**
   * One step towards [to], for a caller that wants movement now rather than a considered route.
   *
   * The fallback when [path] declines - which is what keeps a budget miss invisible: the NPC still moves, it
   * just moves greedily for a tick. Greedy in the old `Locomotion` sense, except that it now checks the step
   * is actually walkable instead of assuming it.
   */
  fun step(from: Vec3L, to: Vec3L): Vec3L? {
    val dx = (to.x - from.x).coerceIn(-1, 1)
    val dy = (to.y - from.y).coerceIn(-1, 1)
    if (dx == 0L && dy == 0L) return null

    val candidates = listOf(
      Vec3L(from.x + dx, from.y + dy, from.z),
      // Sidesteps, so a diagonal blocked by one corner still makes progress rather than standing still.
      Vec3L(from.x + dx, from.y, from.z),
      Vec3L(from.x, from.y + dy, from.z)
    )

    for (candidate in candidates) {
      if (candidate.x == from.x && candidate.y == from.y) continue
      if (!walkQuery.canStep(from, candidate)) continue
      val surface = walkQuery.surfaceAt(candidate) ?: continue
      metrics.step(moved = true)
      return Vec3L(candidate.x, candidate.y, surface)
    }

    metrics.step(moved = false)
    return null
  }

  companion object {
    private val LOG = KotlinLogging.logger { }

    /** Voxels from one floor of a house to the next. */
    private const val STOREY_HEIGHT = 3

    /** As wide as the largest house is deep. */
    private const val STAIRS_MARGIN = 18L

    fun isStoreyApart(z: Long, otherZ: Long): Boolean {
      return abs(z - otherZ) >= STOREY_HEIGHT
    }
  }
}
