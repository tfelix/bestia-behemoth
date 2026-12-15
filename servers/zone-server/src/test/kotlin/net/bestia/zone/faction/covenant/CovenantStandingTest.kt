package net.bestia.zone.faction.covenant

import io.mockk.every
import io.mockk.mockk
import net.bestia.worldgen.core.Faction
import net.bestia.zone.faction.persistence.CovenantWeekRecord
import net.bestia.zone.faction.persistence.CovenantWeekRepository
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CovenantStandingTest {

  private var lastWeek = listOf<CovenantWeekRecord>()
  private val records = mockk<CovenantWeekRepository> { every { findByWeek(4) } answers { lastWeek } }
  private val sut = CovenantStanding(records)

  @Test
  fun `the Circle opposes whichever of Chaos and Eternity got further toward its quota`() {
    lastWeek = listOf(
      record(Faction.CHAOS, score = 30, quota = 40, CovenantResult.MISSED),
      record(Faction.ETERNITY, score = 50, quota = 40, CovenantResult.MET),
      record(Faction.CIRCLE, score = 90, quota = 40, CovenantResult.EXCEEDED),
    )

    sut.refresh(currentWeek = 5)

    assertEquals(Faction.ETERNITY, sut.opposedByCircle())
  }

  @Test
  fun `an Order that met its Covenant carries its Ascendancy everywhere this week`() {
    lastWeek = listOf(
      record(Faction.CHAOS, score = 30, quota = 40, CovenantResult.MISSED),
      record(Faction.ETERNITY, score = 50, quota = 40, CovenantResult.MET),
      record(Faction.CIRCLE, score = 90, quota = 40, CovenantResult.EXCEEDED),
    )

    sut.refresh(currentWeek = 5)

    assertTrue(sut.isGloballyAscendant(Faction.ETERNITY))
    assertTrue(sut.isGloballyAscendant(Faction.CIRCLE))
    assertFalse(sut.isGloballyAscendant(Faction.CHAOS))
  }

  @Test
  fun `a Foothold week names no foe and grants nothing`() {
    lastWeek = Faction.entries.map { record(it, score = 30, quota = 0, CovenantResult.FOOTHOLD) }

    sut.refresh(currentWeek = 5)

    assertNull(sut.opposedByCircle())
    assertFalse(sut.isGloballyAscendant(Faction.CHAOS))
  }

  private fun record(faction: Faction, score: Long, quota: Long, result: CovenantResult): CovenantWeekRecord {
    return CovenantWeekRecord(4, faction, score, quota, 1, result, 0, leader = false)
  }
}
