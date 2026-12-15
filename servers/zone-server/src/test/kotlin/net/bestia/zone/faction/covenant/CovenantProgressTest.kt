package net.bestia.zone.faction.covenant

import io.mockk.every
import io.mockk.mockk
import net.bestia.worldgen.core.Faction
import net.bestia.zone.faction.FactionConfig
import net.bestia.zone.faction.deed.CovenantWeeks
import net.bestia.zone.faction.deed.FactionDeed
import net.bestia.zone.faction.persistence.CovenantWeekRecord
import net.bestia.zone.faction.persistence.CovenantWeekRepository
import net.bestia.zone.faction.persistence.DeedTally
import net.bestia.zone.faction.persistence.DeedTallyRepository
import net.bestia.zone.faction.persistence.WeekMemberRepository
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CovenantProgressTest {

  private var week = 3
  private val weeks = mockk<CovenantWeeks> { every { current() } answers { week } }
  private val tallies = mockk<DeedTallyRepository> {
    every { findByWeek(3) } returns listOf(DeedTally(Faction.ETERNITY, FactionDeed.RIFT_SEALED, 1, 3, points = 25))
  }
  private val members = mockk<WeekMemberRepository> { every { countByWeekAndFaction(any(), any()) } returns 1 }
  private val records = mockk<CovenantWeekRepository> {
    every { findAll() } returns listOf(
      CovenantWeekRecord(2, Faction.ETERNITY, score = 30, quota = 20, activeMembers = 1, CovenantResult.MET, 2, leader = true),
      CovenantWeekRecord(1, Faction.ETERNITY, score = 10, quota = 20, activeMembers = 1, CovenantResult.MISSED, 1, leader = false),
    )
  }
  private val standing = mockk<CovenantStanding> {
    every { opposedByCircle() } returns Faction.ETERNITY
    every { isGloballyAscendant(any()) } answers { firstArg<Faction>() == Faction.ETERNITY }
  }
  private val sut = CovenantProgress(weeks, tallies, members, records, standing, FactionConfig())

  @Test
  fun `each bar shows the week's score so far, its quota, last week's result and the points banked`() {
    val current = sut.current()

    val eternity = current.bars.single { it.faction == Faction.ETERNITY }
    // The last 2 weeks average 20 per member, a tenth more is 22; one member at an even split.
    assertEquals(CovenantProgress.Bar(Faction.ETERNITY, 25, 22, CovenantResult.MET, 3), eternity)
    assertEquals(Faction.ETERNITY, current.opposedByCircle)
    assertEquals(setOf(Faction.ETERNITY), current.globallyAscendant)
  }

  @Test
  fun `the Foothold sets no quota`() {
    week = 1
    every { tallies.findByWeek(1) } returns emptyList()

    val current = sut.current()

    assertTrue(current.foothold)
    assertTrue(current.bars.all { it.quota == 0L })
  }
}
