package net.bestia.zone.pantheon

import io.mockk.every
import io.mockk.mockk
import net.bestia.worldgen.civ.BuildingFunction
import net.bestia.worldgen.civ.SettlementTier
import net.bestia.worldgen.core.Domain
import net.bestia.worldgen.vector.Vec2d
import net.bestia.zone.world.settlement.SettlementSite
import net.bestia.zone.world.settlement.SettlementSiteIndex
import kotlin.test.Test
import kotlin.test.assertEquals

class TempleTownsTest {

  private val sites = mockk<SettlementSiteIndex> {
    every { sitesOf(any()) } returns listOf(
      site(HALE, 0.0, temple = true),
      site(DUNMERE, 3_000.0, temple = true),
      site(BROOK, 1_000.0, temple = true),
      site(HAMLET, 500.0, temple = false),
      site(FENN, 9_000.0, temple = true),
    )
  }
  private val patrons = mockk<TownPatrons> { every { of(any()) } answers { TownPatron(firstArg(), 0, Domain.SEA, null) } }

  private val temples = TempleTowns(sites, patrons)

  @Test
  fun `only towns with a temple count, and the nearest come first`() {
    assertEquals(setOf(HALE, DUNMERE, BROOK, FENN), temples.all)
    assertEquals(listOf(BROOK, DUNMERE), temples.neighboursOf(HALE, 2))
  }

  private fun site(index: Int, x: Double, temple: Boolean): SettlementSite {
    val centre = Vec2d(x, 0.0)
    val buildings = listOfNotNull(
      SettlementSite.Building(index * 10L, BuildingFunction.TEMPLE, centre, centre, 0.0, businessType = -1).takeIf { temple },
    )

    return SettlementSite(index, centre, SettlementTier.entries.first(), population = null, buildings)
  }

  private companion object {
    const val HALE = 1
    const val DUNMERE = 2
    const val BROOK = 3
    const val HAMLET = 4
    const val FENN = 5
  }
}
