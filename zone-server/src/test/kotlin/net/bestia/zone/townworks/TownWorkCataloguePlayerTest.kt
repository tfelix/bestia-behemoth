package net.bestia.zone.townworks

import io.mockk.every
import io.mockk.mockk
import net.bestia.zone.economy.EconomyConfig
import net.bestia.zone.settlement.Town
import net.bestia.zone.settlement.TownRegistry
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

/** A player town lists the gold toward its next level, and nothing once it fell. */
class TownWorkCataloguePlayerTest {

  private val settlement = Town.PLAYER_SETTLEMENT_BASE + TOWN_ID.toInt()
  private val town = mockk<Town> { every { isStanding } returns true }
  private val towns = mockk<TownRegistry> { every { of(TOWN_ID) } returns town }
  private val works = mockk<TownWorks> { every { isBuilt(any(), any()) } returns false }

  private val catalogue = TownWorkCatalogue(mockk(), mockk(), EconomyConfig(), towns, works)

  @Test
  fun `a village lists the gold toward becoming a town`() {
    assertEquals(listOf(TownWork.TOWN_LEVEL), catalogue.offeredIn(settlement))
  }

  @Test
  fun `a town funded as one lists the city next`() {
    every { works.isBuilt(settlement, TownWork.TOWN_LEVEL) } returns true

    assertEquals(listOf(TownWork.TOWN_LEVEL, TownWork.CITY_LEVEL), catalogue.offeredIn(settlement))
  }

  @Test
  fun `a fallen town lists nothing`() {
    every { town.isStanding } returns false

    assertEquals(emptyList(), catalogue.offeredIn(settlement))
  }

  private companion object {
    const val TOWN_ID = 7L
  }
}
