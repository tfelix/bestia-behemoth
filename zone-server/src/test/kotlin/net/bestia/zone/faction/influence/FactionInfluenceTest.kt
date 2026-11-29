package net.bestia.zone.faction.influence

import io.mockk.every
import io.mockk.mockk
import net.bestia.worldgen.core.Faction
import net.bestia.worldgen.place.Province
import net.bestia.worldgen.vector.Vec2d
import net.bestia.zone.config.BootCompletion
import net.bestia.zone.faction.FactionConfig
import net.bestia.zone.faction.deed.CovenantWeeks
import net.bestia.zone.faction.deed.FactionDeed
import net.bestia.zone.faction.persistence.DeedTally
import net.bestia.zone.faction.persistence.DeedTallyRepository
import net.bestia.zone.place.ecs.ProvinceService
import net.bestia.zone.world.WorldService
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class FactionInfluenceTest {

  private val rows = mutableListOf<DeedTally>()
  private val tallies = mockk<DeedTallyRepository> { every { findAll() } answers { rows.toList() } }
  private val weeks = mockk<CovenantWeeks> { every { current() } returns THIS_WEEK }
  private val provinces = mockk<ProvinceService>()
  private val worldService = mockk<WorldService> { every { config.voxelSize } returns 2.0 }
  private val sut = FactionInfluence(tallies, weeks, FactionConfig(), provinces, worldService, BootCompletion())

  @Test
  fun `the Order with the most deed points in a province dominates it`() {
    tally(FactionDeed.RIFT_SEALED, province = 4, points = 20)
    tally(FactionDeed.RIFT_KINDLED, province = 4, points = 12)

    sut.refresh()

    assertEquals(Faction.ETERNITY, sut.dominantIn(4))
    assertNull(sut.dominantIn(5))
  }

  @Test
  fun `each province has its own dominant Order`() {
    tally(FactionDeed.RIFT_SEALED, province = 4, points = 20)
    tally(FactionDeed.RIFT_KINDLED, province = 5, points = 12)

    sut.refresh()

    assertEquals(Faction.ETERNITY, sut.dominantIn(4))
    assertEquals(Faction.CHAOS, sut.dominantIn(5))
  }

  @Test
  fun `a past week's deeds count less`() {
    // 20 points two weeks ago are worth 20 x 0.8 x 0.8 = 12.8 now, less than 13 points this week.
    tally(FactionDeed.RIFT_SEALED, province = 4, points = 20, week = THIS_WEEK - 2)
    tally(FactionDeed.RIFT_TEMPERED, province = 4, points = 13)

    sut.refresh()

    assertEquals(Faction.CIRCLE, sut.dominantIn(4))
  }

  @Test
  fun `a province two Orders hold evenly is dominated by neither`() {
    tally(FactionDeed.RIFT_SEALED, province = 4, points = 10)
    tally(FactionDeed.RIFT_KINDLED, province = 4, points = 10)

    sut.refresh()

    assertNull(sut.dominantIn(4))
  }

  @Test
  fun `the dominant Order at a voxel is the one of the province around it, in metres`() {
    every { provinces.provinceAt(60.0, 80.0) } returns Province(4, "Downs", Province.Seat(Province.SeatKind.WILD, Vec2d(0.0, 0.0), 0), listOf(0))
    every { provinces.provinceAt(180.0, 180.0) } returns null
    tally(FactionDeed.RIFT_SEALED, province = 4, points = 10)

    sut.refresh()

    assertEquals(Faction.ETERNITY, sut.dominantAt(30, 40))
    assertNull(sut.dominantAt(90, 90))
  }

  @Test
  fun `a new world starts with no province dominated`() {
    tally(FactionDeed.RIFT_SEALED, province = 4, points = 10)
    sut.refresh()

    sut.handleWorldRecreated(mockk())

    assertNull(sut.dominantIn(4))
  }

  private fun tally(deed: FactionDeed, province: Int, points: Long, week: Int = THIS_WEEK) {
    rows += DeedTally(deed.faction!!, deed, province, week, points)
  }

  private companion object {
    const val THIS_WEEK = 5
  }
}
