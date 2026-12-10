package net.bestia.zone.townworks.sign

import net.bestia.zone.cluster.CellLoader
import net.bestia.zone.geometry.CellSet
import net.bestia.zone.persistence.Rehydration
import net.bestia.zone.cluster.OwnedCells
import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.worldgen.vector.Aabb
import net.bestia.worldgen.vector.FeatureKind
import net.bestia.worldgen.vector.FootprintFeature
import net.bestia.worldgen.vector.Vec2d
import net.bestia.zone.townworks.TownWorkCatalogue
import net.bestia.zone.ecs.core.World
import net.bestia.zone.entity.StaticEntityKind
import net.bestia.zone.entity.ecs.EntityVisual
import net.bestia.zone.entity.ecs.VisualKind
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.world.WorldService
import net.bestia.zone.world.settlement.SettlementSiteIndex
import net.bestia.zone.world.stream.ChunkCoords
import net.bestia.zone.world.stream.ChunkService
import org.springframework.stereotype.Component
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.roundToLong
import kotlin.math.sin

/**
 * The signs of the generated towns that list a work. A player town has a city sign of its own; these give the other
 * towns the same place to gather. Not stored, like the start-town boards: every boot raises them from the world.
 */
@Component
class TownSigns(
  private val sites: SettlementSiteIndex,
  private val catalogue: TownWorkCatalogue,
  private val worldService: WorldService,
  private val chunks: ChunkService,
  private val ownedCells: OwnedCells,
) : CellLoader {

  /** Boot only. */
  fun raiseAll(world: World) {
    read(ownedCells.current()).into(world)
  }

  /** Nothing is read ahead: where these stand is asked of the terrain, which only the tick may do. */
  override fun read(cells: CellSet): Rehydration {
    return Rehydration { world -> raise(world, cells) }
  }

  private fun raise(world: World, cells: CellSet) {
    val towns = sites.entries().map { it.index }.filter { catalogue.offeredIn(it).isNotEmpty() }
    var raised = 0

    for (settlement in towns) {
      val centre = sites.siteOf(settlement)?.centre ?: continue
      val at = spotNear(centre)
      if (at == null) {
        LOG.warn { "Town $settlement has no free spot near its centre for a town sign" }
        continue
      }
      if (!ownedCells.owns(at, cells)) continue
      raise(world, settlement, at)
      raised++
    }

    LOG.info { "Raised $raised town sign(s)" }
  }

  private fun raise(world: World, settlement: Int, at: Vec3L) {
    world.createEntity { id ->
      add(id, Position.fromVec3(at))
      add(id, EntityVisual(VisualKind.STRUCTURE, StaticEntityKind.TOWN_SIGN.ordinal.toLong()))
      add(id, TownSign(settlement))
    }
  }

  /** The first spot on growing rings around [centre] that stands clear of every building. */
  private fun spotNear(centre: Vec2d): Vec3L? {
    val buildings = buildingsAround(centre)

    for (ring in 0..MAX_RINGS) {
      val radius = ring * RING_STEP_METRES
      val steps = max(1, ring * SPOTS_PER_RING_STEP)
      for (step in 0 until steps) {
        val angle = 2.0 * PI * step / steps
        val spot = Vec2d(centre.x + radius * cos(angle), centre.y + radius * sin(angle))
        if (buildings.none { it.within(spot.x, spot.y, CLEARANCE_METRES) }) {
          return standingAt(spot)
        }
      }
    }

    return null
  }

  private fun buildingsAround(centre: Vec2d): List<FootprintFeature> {
    val reach = MAX_RINGS * RING_STEP_METRES + LARGEST_BUILDING_METRES
    val area = Aabb(centre.x - reach, centre.y - reach, centre.x + reach, centre.y + reach)

    return worldService.generated.world.features.query(area)
      .filter { it.kind == FeatureKind.BUILDING }
      .filterIsInstance<FootprintFeature>()
  }

  private fun standingAt(spot: Vec2d): Vec3L? {
    val config = chunks.config
    val x = (spot.x / config.voxelSize).roundToLong()
    val y = (spot.y / config.voxelSize).roundToLong()
    val ground = chunks.surfaceElevationAt(x, y) ?: return null

    return Vec3L(x, y, ChunkCoords.standingZ(config, ground))
  }

  private companion object {
    val LOG = KotlinLogging.logger { }

    const val RING_STEP_METRES = 2.0
    const val MAX_RINGS = 20
    const val SPOTS_PER_RING_STEP = 8

    /** Room around the sign, so it neither touches a wall nor blocks a door. */
    const val CLEARANCE_METRES = 1.5

    /** Far enough out that a building whose footprint reaches the last ring is still asked. */
    const val LARGEST_BUILDING_METRES = 30.0
  }
}
