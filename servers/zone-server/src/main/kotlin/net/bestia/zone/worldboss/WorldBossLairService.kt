package net.bestia.zone.worldboss

import net.bestia.zone.geometry.UndividedGround
import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.worldgen.coast.CoastChannels
import net.bestia.worldgen.coast.ShoreKind
import net.bestia.worldgen.core.FloatLayer
import net.bestia.worldgen.core.LayerId
import net.bestia.worldgen.history.SiteChannels
import net.bestia.worldgen.pipeline.GeneratedWorld
import net.bestia.worldgen.vector.FeatureKind
import net.bestia.worldgen.vector.MarkerFeature
import net.bestia.worldgen.vector.PointMarker
import net.bestia.worldgen.vector.Vec2d
import net.bestia.zone.bestia.BestiaCatalogue
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.ai.ecs.Leash
import net.bestia.zone.navigation.route.GroundRoute
import net.bestia.zone.spawn.ecs.DenIdentity
import net.bestia.zone.world.WorldService
import net.bestia.zone.world.stream.ChunkCoords
import net.bestia.zone.worldboss.agenda.BossRoutines
import net.bestia.zone.worldboss.agenda.CaveWays
import org.springframework.stereotype.Service

/** Where the world bosses that live in a lair today have it. What each of them does is in [WorldBosses]. */
@Service
class WorldBossLairService(
  private val worldService: WorldService,
  private val bestiaCatalogue: BestiaCatalogue,
  private val routines: BossRoutines,
  private val bosses: WorldBosses,
) : UndividedGround {

  /**
   * @property monster index into `Chronicle.monsters`
   * @property wayOut from the lair to the open, for a lair in a cave; null for one under the sky
   */
  data class Lair(
    val identity: DenIdentity,
    val bestiaId: Long,
    val monster: Int,
    val position: Vec3L,
    val wayOut: GroundRoute? = null,
  ) {

    /** Where the boss steps into the open, the middle of its territory. */
    val gate: GroundRoute.Point
      get() {
        return wayOut?.points?.last() ?: GroundRoute.Point(position.x, position.y)
      }

    /** The lair as a point of a way: only one in a cave has a height of its own. */
    val spot: GroundRoute.Point
      get() {
        return GroundRoute.Point(position.x, position.y, position.z.takeIf { wayOut != null })
      }
  }

  val lairs: List<Lair> by lazy { resolve() }

  /** The routine of a boss must not cross to another node, nor a fight at the edge of its territory. */
  override fun grounds(): List<UndividedGround.Ground> {
    val metres = worldService.config.voxelSize

    return lairs.flatMap { lair ->
      val territory = routines.of(lair.bestiaId).territoryMetres + FIGHT_RADIUS_METRES
      listOf(
        UndividedGround.Ground(lair.position.x * metres, lair.position.y * metres, FIGHT_RADIUS_METRES),
        UndividedGround.Ground(lair.gate.x * metres, lair.gate.y * metres, territory),
      )
    }
  }

  fun lairOf(featureId: Long): Lair? {
    return lairs.firstOrNull { it.identity.featureId == featureId }
  }

  /** Killed or caught by players, and so gone for the rest of this world. */
  fun isSlain(featureId: Long): Boolean {
    return bosses.of(featureId)?.defeat != null
  }

  private fun resolve(): List<Lair> {
    val byIdentifier = bestiaCatalogue.all().associate { it.identifier to it.id }
    return lairsOf(worldService.generated, worldService.record.id) { identifier ->
      byIdentifier[identifier] ?: run {
        LOG.warn { "No species '$identifier' for a world boss lair" }
        null
      }
    }
  }

  internal companion object {
    private val LOG = KotlinLogging.logger { }

    /** Room for a fight, which ends a [Leash] away from where it began. */
    const val FIGHT_RADIUS_METRES = 150.0

    internal fun lairsOf(generated: GeneratedWorld, worldId: Long, bestiaIdOf: (String) -> Long?): List<Lair> {
      val config = generated.config
      val monsters = generated.world.chronicle.monsters

      return generated.world.features.all()
        .filter { it.kind == FeatureKind.LAIR }
        .filterIsInstance<PointMarker>()
        .mapNotNull { marker ->
          val monster = monsters.getOrNull(marker.attribute(SiteChannels.MONSTER).toInt()) ?: return@mapNotNull null
          val bestiaId = bestiaIdOf(monster.boss.identifier) ?: return@mapNotNull null

          // A cave lair lies on the cave floor, every other one on the ground.
          val caveFloor = marker.attribute(SiteChannels.ELEVATION)
          val home = if (caveFloor.isNaN()) landFor(generated, marker.position) else marker.position
          val floor = if (caveFloor.isNaN()) generated.base.heightAt(home.x, home.y) else caveFloor

          Lair(
            identity = DenIdentity(marker.id.value, worldId, generated.world.pipelineVersion),
            bestiaId = bestiaId,
            monster = monster.index,
            position = Vec3L(
              x = (home.x / config.voxelSize).toLong(),
              y = (home.y / config.voxelSize).toLong(),
              z = ChunkCoords.standingZ(config, floor)
            ),
            wayOut = if (caveFloor.isNaN()) null else CaveWays.out(generated, marker.position),
          )
        }
    }

    /**
     * A lair out at sea keeps its boss on the nearest beach: nothing in the zone swims, so a boss left at sea could
     * never be reached. Any other lair stays where it is.
     */
    private fun landFor(generated: GeneratedWorld, lair: Vec2d): Vec2d {
      if (isDry(generated, lair)) return lair

      return shoreNear(generated, lair) ?: lair.also { LOG.warn { "No dry shore near the lair at $lair" } }
    }

    /** The first dry spot behind the coast nearest to [at], a gentle shore before a cliff or a marsh. */
    internal fun shoreNear(generated: GeneratedWorld, at: Vec2d): Vec2d? {
      val nearestFirst = generated.world.features.all()
        .filter { it.kind == FeatureKind.COASTLINE }
        .filterIsInstance<MarkerFeature>()
        .map { it to it.centerline.project(at) }
        .sortedBy { (_, projection) -> projection.distance }
      val (gentle, rough) = nearestFirst.partition { (line, projection) -> shoreKindAt(line, projection.u) !in ROUGH_SHORES }

      for ((_, projection) in gentle + rough) {
        val inland = (projection.point - at).normalized()
        for (setback in SHORE_SETBACKS) {
          val spot = projection.point + inland * setback
          if (isDry(generated, spot)) return spot
        }
      }
      return null
    }

    private fun shoreKindAt(line: MarkerFeature, u: Double): ShoreKind? {
      val table = line.stations ?: return null
      return ShoreKind.entries.getOrNull(table.sample(table.channel(CoastChannels.SHORE_KIND), u).toInt())
    }

    /** Above the sea and not in a lake, the test `Invariants.checkSpawnersAreOnDryLand` makes for a den. */
    private fun isDry(generated: GeneratedWorld, at: Vec2d): Boolean {
      val config = generated.config
      if (generated.base.heightAt(at.x, at.y) <= config.seaLevel + DRY_MARGIN) return false

      val waterLevel = generated.world.layers[LayerId.WATER_LEVEL] as? FloatLayer ?: return true
      val metres = config.baseResolution.metresPerCell

      return waterLevel[(at.x / metres).toInt(), (at.y / metres).toInt()].isNaN()
    }

    private val ROUGH_SHORES = setOf(ShoreKind.SEA_CLIFF, ShoreKind.SALT_MARSH)

    /** Metres behind the waterline to try, nearest first. */
    private val SHORE_SETBACKS = listOf(4.0, 8.0, 16.0, 32.0, 64.0)

    /** Metres above the sea, so the boss does not stand in the surf. */
    private const val DRY_MARGIN = 0.5
  }
}
