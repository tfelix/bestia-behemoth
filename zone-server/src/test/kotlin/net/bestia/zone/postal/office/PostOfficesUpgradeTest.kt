package net.bestia.zone.postal.office

import io.mockk.every
import io.mockk.mockk
import net.bestia.worldgen.civ.BuildingFunction
import net.bestia.worldgen.civ.SettlementTier
import net.bestia.worldgen.pop.BusinessCatalogue
import net.bestia.worldgen.vector.Vec2d
import net.bestia.zone.cartography.SettlementNames
import net.bestia.zone.economy.EconomyConfig
import net.bestia.zone.townworks.TownWork
import net.bestia.zone.townworks.TownWorks
import net.bestia.zone.world.settlement.SettlementSite
import net.bestia.zone.world.settlement.SettlementSiteIndex
import net.bestia.zone.world.settlement.StartTownMarkets
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class PostOfficesUpgradeTest {

  private val postOffice = SettlementSite.Building(
    propId = 1, function = BuildingFunction.entries.first(), centre = Vec2d(0.0, 0.0), door = Vec2d(1.0, 0.0),
    floorElevation = 0.0, businessType = BusinessCatalogue.ALL.indexOfFirst { it.id == PostOffices.POST_OFFICE },
  )
  private val sites = mockk<SettlementSiteIndex> {
    every { siteOf(any()) } answers {
      SettlementSite(firstArg(), Vec2d(0.0, 0.0), SettlementTier.entries.first(), null, listOf(postOffice))
    }
  }
  private val startTowns = mockk<StartTownMarkets> { every { isStartTown(any()) } answers { firstArg<Int>() == START_TOWN } }
  private val names = mockk<SettlementNames> { every { all } returns mapOf(VILLAGE to "Eastmere", START_TOWN to "Hub") }
  private var built = false
  private val works = mockk<TownWorks> { every { isBuilt(any(), TownWork.POST_OFFICE_UPGRADE) } answers { built } }

  private val offices = PostOffices(mockk(), sites, startTowns, mockk(), mockk(), names, works, EconomyConfig())

  @Test
  fun `a village office is level 2 at the usual freight until its town funds the upgrade`() {
    assertEquals(PostOffices.Office(VILLAGE, "Eastmere", 2), offices.officeOf(VILLAGE))

    built = true

    assertEquals(PostOffices.Office(VILLAGE, "Eastmere", 3, freightFactor = 0.85), offices.officeOf(VILLAGE))
  }

  @Test
  fun `a start town's office stays at the highest level and only gets cheaper`() {
    built = true

    assertEquals(PostOffices.Office(START_TOWN, "Hub", 3, freightFactor = 0.85), offices.officeOf(START_TOWN))
  }

  private companion object {
    const val VILLAGE = 4
    const val START_TOWN = 5
  }
}
