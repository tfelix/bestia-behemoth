package net.bestia.zone.worldboss.agenda

import net.bestia.worldgen.vector.Vec2d
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.navigation.route.GroundRoute
import net.bestia.zone.navigation.route.GroundRoute.Point
import net.bestia.zone.navigation.route.GroundRoutes
import net.bestia.zone.spawn.ecs.WildSpawnerService
import net.bestia.zone.world.WorldService
import net.bestia.zone.world.stream.ChunkCoords
import net.bestia.zone.world.stream.ChunkService
import net.bestia.zone.worldboss.WorldBossLairService
import net.bestia.zone.worldboss.WorldBossState
import org.springframework.stereotype.Component
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToLong
import kotlin.math.sin
import kotlin.random.Random

/** Where a world boss goes on its rounds, and by which way. Surveys the ground, so off the tick but for [standingAt]. */
@Component
class BossTerritory(
  private val lairs: WorldBossLairService,
  private val wildDens: WildSpawnerService,
  private val routes: GroundRoutes,
  private val chunks: ChunkService,
  private val worldService: WorldService,
) {

  /** A spot to patrol to, or null when the dice only fell on water. */
  fun patrolSpot(state: WorldBossState, routine: BossRoutine, random: Random): Point? {
    val gate = gateOf(state)
    val angle = random.nextDouble() * 2 * PI
    val tiles = tilesOf(routine.territoryMetres) * random.nextDouble(NEAREST_SHARE, 1.0)
    val spot = Point(gate.x + (cos(angle) * tiles).roundToLong(), gate.y + (sin(angle) * tiles).roundToLong())
    val wanted = if (routine.alongShore) shoreNear(spot) else spot

    return wanted?.takeIf { isInTerritory(it, gate, routine) && standingAt(it) != null }
  }

  /** The den of some wild bestia in its territory, where there is prey; null when there is none. */
  fun huntingGround(state: WorldBossState, routine: BossRoutine, random: Random): Point? {
    val gate = gateOf(state)

    return wildDens.dens.asSequence()
      .map { Point(it.position.x, it.position.y) }
      .filter { isInTerritory(it, gate, routine) && standingAt(it) != null }
      .toList()
      .randomOrNull(random)
  }

  /** The way on foot, out of the cave and into it where the lair is in one. Null when there is none. */
  fun way(state: WorldBossState, from: Point, to: Point): GroundRoute? {
    val wayOut = lairs.lairOf(state.id)?.wayOut ?: return routes.between(from, to)
    val goesIn = wayOut.points.reversed()

    return when {
      from.z != null && to.z != null -> GroundRoute(between(wayOut, from, to))
      from.z != null -> joined(between(wayOut, from, wayOut.points.last()), to, emptyList())
      to.z != null -> joined(listOf(from), goesIn.first(), goesIn)
      else -> routes.between(from, to)
    }
  }

  /** The voxel somebody stands on at [spot], or null on water. Cheap enough for the tick. */
  fun standingAt(spot: Point): Vec3L? {
    if (spot.z != null) return Vec3L(spot.x, spot.y, spot.z)

    val config = worldService.config
    val elevation = chunks.surfaceElevationAt(spot.x, spot.y) ?: return null
    if (elevation <= config.seaLevel) return null

    return Vec3L(spot.x, spot.y, ChunkCoords.standingZ(config, elevation))
  }

  private fun joined(before: List<Point>, target: Point, after: List<Point>): GroundRoute? {
    val outside = routes.between(before.last().onSurface(), target.onSurface()) ?: return null

    return GroundRoute(before + outside.points.drop(1) + after)
  }

  /** The points of the cave from the one nearest to [from] to the one nearest to [to], in either direction. */
  private fun between(cave: GroundRoute, from: Point, to: Point): List<Point> {
    val start = cave.points.indices.minBy { cave.points[it].distanceTo(from) }
    val end = cave.points.indices.minBy { cave.points[it].distanceTo(to) }
    val stations = if (start <= end) start..end else start downTo end

    return listOf(from) + stations.map { cave.points[it] }
  }

  private fun Point.onSurface(): Point {
    return Point(x, y)
  }

  private fun gateOf(state: WorldBossState): Point {
    return lairs.lairOf(state.id)?.gate ?: state.lair
  }

  private fun isInTerritory(spot: Point, gate: Point, routine: BossRoutine): Boolean {
    return spot.distanceTo(gate) <= tilesOf(routine.territoryMetres)
  }

  private fun shoreNear(spot: Point): Point? {
    val metres = worldService.config.voxelSize
    val shore = WorldBossLairService.shoreNear(worldService.generated, Vec2d(spot.x * metres, spot.y * metres)) ?: return null

    return Point((shore.x / metres).toLong(), (shore.y / metres).toLong())
  }

  private fun tilesOf(metres: Double): Double {
    return metres / worldService.config.voxelSize
  }

  private companion object {
    /** A patrol goes at least this share of the way to the edge, so one can see that it goes anywhere. */
    const val NEAREST_SHARE = 0.4
  }
}
