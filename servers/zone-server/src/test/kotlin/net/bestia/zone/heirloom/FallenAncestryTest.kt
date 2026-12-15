package net.bestia.zone.heirloom

import net.bestia.worldgen.dress.FixtureChannels
import net.bestia.worldgen.dress.FixtureKind
import net.bestia.worldgen.pop.EconomyProbe
import net.bestia.worldgen.render.optionalAttribute
import net.bestia.worldgen.vector.FeatureKind
import net.bestia.worldgen.vector.PointMarker
import net.bestia.zone.world.GeneratedWorlds
import net.bestia.zone.world.ReadsLargeWorlds
import net.bestia.zone.world.SettlementLoreService
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@ReadsLargeWorlds
class FallenAncestryTest {

  private val seed = GeneratedWorlds.SEEDS.first()
  private val world = GeneratedWorlds.of(seed)
  private val chronicle = world.world.chronicle

  private val fallen = world.world.features.all()
    .filter { it.kind == FeatureKind.FIXTURE }
    .filterIsInstance<PointMarker>()
    .filter { it.optionalAttribute(FixtureChannels.KIND)?.toInt() == FixtureKind.FALLEN_REMAINS.ordinal }
    .map { FallenAncestry.Fallen(it.attribute(FixtureChannels.SITE).toInt(), it.attribute(FixtureChannels.ORDER).toInt(), it.position) }

  private val towns = SettlementLoreService.settlementPositions(world)
    .filterKeys { chronicle.settlementStood(it, chronicle.presentYear) }
    .mapNotNull { (index, at) ->
      val households = EconomyProbe.summaryFor(world.world, index)?.householdCount ?: 0
      if (households > 0) FallenAncestry.Town(index, at, households, claims = emptyMap()) else null
    }

  @Test
  fun `each family lost at most one, in a town near where he fell`() {
    val heirlooms = FallenAncestry.assign(fallen, towns, chronicle, seed)
    println("${heirlooms.size} of ${fallen.size} fallen have a family, in ${heirlooms.map { it.settlement }.toSet().size} towns")

    assertTrue(heirlooms.size > fallen.size / 2, "most fallen soldiers have no family")
    val families = heirlooms.groupBy { it.settlement to it.household }
    assertTrue(families.values.all { it.size == 1 }, "a family lost two soldiers")
    for (heirloom in heirlooms) {
      val town = towns.single { it.settlement == heirloom.settlement }
      assertTrue(town.at.distanceTo(heirloom.at) <= SettlementLoreService.NEARBY_RANGE, "a family far from its fallen")
      assertTrue(heirloom.household in 0 until town.households)
    }
  }

  @Test
  fun `a soldier falls in a battle of his field or the end of his town`() {
    val heirlooms = FallenAncestry.assign(fallen, towns, chronicle, seed)

    assertTrue(heirlooms.any { it.cause != null }, "no fallen soldier has a battle")
    for (heirloom in heirlooms.filter { it.cause != null }) {
      val event = chronicle.events.single { it.id == heirloom.cause }
      assertTrue(event.year >= chronicle.sites[heirloom.site].year, "fell before his field was fought over")
    }
  }

  @Test
  fun `a family that claims an old house keeps it on its heirloom`() {
    val first = FallenAncestry.assign(fallen, towns, chronicle, seed).first()
    val town = towns.single { it.settlement == first.settlement }
    val claimed = towns.map { if (it == town) FallenAncestry.Town(it.settlement, it.at, it.households, mapOf(0 to 7)) else it }

    val heirloom = FallenAncestry.assign(fallen, claimed, chronicle, seed).firstOrNull { it.settlement == town.settlement }

    assertEquals(0, heirloom?.household)
    assertEquals(7, heirloom?.house)
  }

  @Test
  fun `the same world gives the same families`() {
    assertEquals(FallenAncestry.assign(fallen, towns, chronicle, seed), FallenAncestry.assign(fallen.shuffled(), towns, chronicle, seed))
  }
}
