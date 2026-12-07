package net.bestia.zone.heirloom

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.worldgen.civ.BuildingFunction
import net.bestia.worldgen.dress.FixtureChannels
import net.bestia.worldgen.dress.FixtureKind
import net.bestia.worldgen.render.optionalAttribute
import net.bestia.worldgen.vector.FeatureKind
import net.bestia.worldgen.vector.PointMarker
import net.bestia.worldgen.vector.Vec2d
import net.bestia.zone.entity.observe.WorldTarget
import net.bestia.zone.townsfolk.knowledge.KnowledgeService
import net.bestia.zone.townsfolk.knowledge.LineageClaims
import net.bestia.zone.world.SettlementLoreService
import net.bestia.zone.world.WorldRecreatedEvent
import net.bestia.zone.world.WorldService
import net.bestia.zone.world.settlement.SettlementSiteIndex
import org.springframework.context.event.EventListener
import org.springframework.stereotype.Service

/**
 * Every family's heirloom in the world, worked out the first time somebody asks.
 *
 * Derived from the world and never stored, like the households themselves. Tick-thread only: it reads the
 * settlement sites and what the towns know, which are both built on the tick.
 */
@Service
class Heirlooms(
  private val worldService: WorldService,
  private val sites: SettlementSiteIndex,
  private val knowledge: KnowledgeService,
) {

  private var byRemains: Map<WorldTarget, Heirloom>? = null

  fun all(): Collection<Heirloom> = index().values

  fun at(remains: WorldTarget): Heirloom? = index()[remains]

  fun inTown(settlement: Int): List<Heirloom> = all().filter { it.settlement == settlement }

  @EventListener
  fun handleWorldRecreated(event: WorldRecreatedEvent) {
    byRemains = null
  }

  private fun index(): Map<WorldTarget, Heirloom> {
    byRemains?.let { return it }

    val generated = worldService.generated
    val chronicle = generated.world.chronicle
    val fallen = generated.world.features.all()
      .filter { it.kind == FeatureKind.FIXTURE }
      .filterIsInstance<PointMarker>()
      .filter { it.optionalAttribute(FixtureChannels.KIND)?.toInt() == FixtureKind.FALLEN_REMAINS.ordinal }
      .map {
        FallenAncestry.Fallen(it.attribute(FixtureChannels.SITE).toInt(), it.attribute(FixtureChannels.ORDER).toInt(), it.position)
      }
    val positions = SettlementLoreService.settlementPositions(generated)
    val towns = sites.entries().mapNotNull { entry -> townOf(entry.index, positions) }

    val built = FallenAncestry.assign(fallen, towns, chronicle, worldService.record.seed).associateBy { it.remains }
    LOG.info { "${built.size} of ${fallen.size} fallen soldiers have a family in a town nearby" }
    byRemains = built

    return built
  }

  private fun townOf(settlement: Int, positions: Map<Int, Vec2d>): FallenAncestry.Town? {
    val site = sites.siteOf(settlement) ?: return null
    val people = site.population ?: return null
    val households = minOf(people.householdCount, site.buildingsOf(BuildingFunction.RESIDENCE).size)
    if (households == 0) return null

    return FallenAncestry.Town(settlement, site.centre, households, claimsIn(settlement, positions))
  }

  /** Household → the old house it claims. */
  private fun claimsIn(settlement: Int, positions: Map<Int, Vec2d>): Map<Int, Int> {
    val chronicle = worldService.generated.world.chronicle
    val town = knowledge.of(settlement)

    return LineageClaims.at(chronicle, settlement, worldService.record.seed, positions)
      .mapNotNull { claim ->
        val household = town.holdersOf(claim.topic).firstOrNull() ?: return@mapNotNull null
        household to claim.topic - LineageClaims.TOPIC_BASE
      }
      .toMap()
  }

  private companion object {
    val LOG = KotlinLogging.logger { }
  }
}
