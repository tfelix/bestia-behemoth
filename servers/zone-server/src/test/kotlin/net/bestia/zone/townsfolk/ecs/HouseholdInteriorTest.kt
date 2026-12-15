package net.bestia.zone.townsfolk.ecs

import io.mockk.every
import io.mockk.mockk
import net.bestia.worldgen.civ.BuildingFunction
import net.bestia.worldgen.civ.SettlementTier
import net.bestia.worldgen.core.WorldConfig
import net.bestia.worldgen.pop.BusinessCatalogue
import net.bestia.worldgen.pop.PopulationSummary
import net.bestia.worldgen.vector.Vec2d
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.structure.StructurePieceCatalogue
import net.bestia.zone.structure.prefab.BuildingAnchors
import net.bestia.zone.structure.prefab.BuildingPrefabCatalogue
import net.bestia.zone.townsfolk.domain.OccupationCatalogue
import net.bestia.zone.townsfolk.perception.NoLanternRoutes
import net.bestia.zone.world.WorldService
import net.bestia.zone.world.settlement.SettlementSite
import net.bestia.zone.world.settlement.SettlementSiteIndex
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull

/**
 * Where a household sleeps and works once its buildings are real prefabs: the shipped `house` and `workshop`, with
 * the beds and the workbench their files give them, set down the way the town sets them.
 */
class HouseholdInteriorTest {

  private val potter = BusinessCatalogue.ALL.indexOfFirst { it.id == "potter" }

  private val site = SettlementSite(
    index = SETTLEMENT,
    centre = Vec2d(500.0, 500.0),
    tier = SettlementTier.entries.first(),
    population = PopulationSummary(
      settlement = SETTLEMENT,
      position = Vec2d(500.0, 500.0),
      population = 4,
      wealth = 0.4,
      householdCount = 1,
      seed = 0xB0_0BL,
      businesses = listOf(potter to 1),
      sectors = intArrayOf(10, 10, 5, 3, 2, 2, 1)
    ),
    unordered = listOf(
      building(10, BuildingFunction.RESIDENCE, at = 100.0, prefab = SettlementSite.Prefab(HOUSE, 0, 100, 0)),
      building(50, BuildingFunction.CRAFT, at = 500.0, businessType = potter, prefab = SettlementSite.Prefab(WORKSHOP, 1, 500, 0)),
    )
  )

  private val sites = mockk<SettlementSiteIndex> {
    every { siteOf(SETTLEMENT) } returns site
    every { doorstepOf(any()) } answers { firstArg<SettlementSite.Building>().door.let { Vec3L(it.x.toLong(), it.y.toLong(), 10) } }
  }

  private val worldService = mockk<WorldService> {
    every { config } returns WorldConfig(seed = 1L)
  }

  private val anchors = BuildingAnchors(
    BuildingPrefabCatalogue(StructurePieceCatalogue().apply { load() }).apply { load() }, worldService
  )

  private val sut = HouseholdPlacement(sites, OccupationCatalogue().apply { load() }, TownsfolkResidencyConfig(), NoLanternRoutes, anchors)

  @Test
  fun `each resident sleeps in a bed upstairs, and the doorstep stays the house's door`() {
    val placed = assertNotNull(sut.of(SETTLEMENT, 0))

    // The house's beds stand at (6, 1) and (1, 1) on its second storey, three metres over its floor at 10.
    assertEquals(listOf(Vec3L(106, 1, 13), Vec3L(101, 1, 13)), placed.beds)
    assertEquals(Vec3L(106, 1, 13), placed.bedOf(placed.residents.first()))
    if (placed.residents.size > 1) {
      assertNotEquals(placed.bedOf(placed.residents[0]), placed.bedOf(placed.residents[1]), "two people in one bed")
    }
    assertEquals(Vec3L(100, 0, 10), placed.home)
  }

  @Test
  fun `a craftsman works at the workbench inside, turned with the building`() {
    val placed = assertNotNull(sut.of(SETTLEMENT, 0))

    // The workshop's bench is at (4, 6); one turn takes it to (6, -4) from the origin.
    assertEquals(Vec3L(506, -4, 10), placed.workplace)
  }

  private fun building(
    propId: Long,
    function: BuildingFunction,
    at: Double,
    businessType: Int = SettlementSiteIndex.NO_BUSINESS,
    prefab: SettlementSite.Prefab,
  ): SettlementSite.Building {
    return SettlementSite.Building(
      propId = propId,
      function = function,
      centre = Vec2d(at, 0.0),
      door = Vec2d(at, 0.0),
      floorElevation = 10.0,
      businessType = businessType,
      prefab = prefab
    )
  }

  private companion object {
    const val SETTLEMENT = 12
    const val HOUSE = 2
    const val WORKSHOP = 6
  }
}
