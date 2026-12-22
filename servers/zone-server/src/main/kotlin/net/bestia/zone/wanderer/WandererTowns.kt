package net.bestia.zone.wanderer

import net.bestia.zone.navigation.route.GroundRoute
import net.bestia.worldgen.civ.SettlementTier
import net.bestia.zone.townsfolk.knowledge.ChronicleNames
import net.bestia.zone.world.WorldRecreatedEvent
import net.bestia.zone.world.WorldService
import net.bestia.zone.world.settlement.SettlementFates
import net.bestia.zone.world.settlement.StandingSettlements
import org.springframework.context.event.EventListener
import org.springframework.stereotype.Component
import kotlin.math.roundToLong

/**
 * The towns a company can go to. Holds its own list because `SettlementSiteIndex` belongs to the tick thread, and
 * companies are planned off it.
 */
@Component
class WandererTowns(
  private val worldService: WorldService,
  private val fates: SettlementFates,
) {

  /** @property at the middle of the town, where its square is */
  data class Town(val index: Int, val at: GroundRoute.Point, val tier: SettlementTier, val radiusTiles: Double)

  @Volatile
  private var cached: Map<Int, Town>? = null

  @EventListener
  fun handleWorldRecreated(event: WorldRecreatedEvent) {
    cached = null
  }

  /** The towns that still stand. */
  fun standing(): List<Town> {
    val fallen = fates.fallen()
    return all().values.filter { it.index !in fallen }
  }

  fun town(index: Int): Town? {
    return all()[index]?.takeUnless { fates.hasFallen(index) }
  }

  fun nearest(at: GroundRoute.Point): Town? {
    return standing().minByOrNull { it.at.distanceTo(at) }
  }

  /** The town whose ground covers [at], the smallest where two overlap. */
  fun covering(at: GroundRoute.Point): Town? {
    return standing().filter { it.at.distanceTo(at) <= it.radiusTiles }.minByOrNull { it.radiusTiles }
  }

  fun named(name: String): Town? {
    return standing().firstOrNull { nameOf(it.index).equals(name.trim(), ignoreCase = true) }
  }

  fun nameOf(index: Int): String {
    return ChronicleNames.placeOf(worldService.generated.world.chronicle, index) ?: "#$index"
  }

  private fun all(): Map<Int, Town> {
    return cached ?: read().also { cached = it }
  }

  private fun read(): Map<Int, Town> {
    val voxel = worldService.config.voxelSize
    return StandingSettlements.of(worldService.generated)
      .entriesOf(SettlementTier.entries.toSet())
      .associate { entry ->
        val at = GroundRoute.Point((entry.x / voxel).roundToLong(), (entry.y / voxel).roundToLong())
        entry.index to Town(entry.index, at, entry.tier, entry.footprintRadius / voxel)
      }
  }
}
