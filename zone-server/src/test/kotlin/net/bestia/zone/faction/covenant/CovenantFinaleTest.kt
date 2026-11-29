package net.bestia.zone.faction.covenant

import net.bestia.worldgen.core.Faction
import net.bestia.zone.faction.FactionConfig
import net.bestia.zone.faction.persistence.CovenantWeekRecord
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class CovenantFinaleTest {

  private val sut = CovenantFinale(FactionConfig.Covenant(neglectWeeks = 3, neglectMet = 2, catchUpShare = 0.4))
  private val noMembers = Faction.entries.associateWith { 0L }

  @Test
  fun `the docs' examples - a world ending at 80 or 104 percent of its life span`() {
    val watchful = Faction.entries.flatMap { faction -> (2..4).map { week(it, faction, CovenantResult.MET, points = 0) } }

    assertEquals(mapOf(Faction.CHAOS to 20, Faction.ETERNITY to 0, Faction.CIRCLE to 0), sut.of(watchful, 80, noMembers, 1).tallies)
    assertEquals(mapOf(Faction.CHAOS to 0, Faction.ETERNITY to 4, Faction.CIRCLE to 40), sut.of(watchful, 104, noMembers, 1).tallies)
    assertEquals(40, sut.of(watchful, 400, noMembers, 1).tallies[Faction.ETERNITY], "T stops at 150")
  }

  @Test
  fun `an Order that met only one of the last three weeks keeps its banked points but gets no tally`() {
    val weeks = listOf(
      week(2, Faction.CHAOS, CovenantResult.MET, points = 2),
      week(3, Faction.CHAOS, CovenantResult.MISSED, points = 1),
      week(4, Faction.CHAOS, CovenantResult.MISSED, points = 1),
    )

    val outcome = sut.of(weeks, 50, noMembers, 1)

    assertEquals(0, outcome.tallies[Faction.CHAOS])
    assertEquals(4, outcome.totals[Faction.CHAOS])
  }

  @Test
  fun `the lowest Order banks at least 40 percent of the highest total`() {
    val weeks = listOf(week(2, Faction.ETERNITY, CovenantResult.EXCEEDED, points = 100), week(2, Faction.CHAOS, CovenantResult.MISSED, points = 10))

    val totals = sut.of(weeks, 100, noMembers, 1).totals

    assertEquals(mapOf(Faction.ETERNITY to 100, Faction.CHAOS to 40, Faction.CIRCLE to 40), totals)
  }

  @Test
  fun `the highest total wins, then the higher tally, then more weeks met, then fewer members`() {
    val evenBanks = listOf(
      week(2, Faction.CHAOS, CovenantResult.MET, points = 20), week(3, Faction.CHAOS, CovenantResult.MET, points = 20),
      week(2, Faction.ETERNITY, CovenantResult.MET, points = 40), week(3, Faction.ETERNITY, CovenantResult.MET, points = 20),
    )
    // At T 80 Chaos's tally of 20 evens the totals at 60, and the tally decides.
    assertEquals(Faction.CHAOS, sut.of(evenBanks, 80, noMembers, 1).winner)

    val evenAll = Faction.entries.map { week(2, it, CovenantResult.MISSED, points = 10) }
    val members = mapOf(Faction.CHAOS to 50L, Faction.ETERNITY to 20L, Faction.CIRCLE to 30L)
    assertEquals(Faction.ETERNITY, sut.of(evenAll, 100, members, 1).winner)
  }

  private fun week(week: Int, faction: Faction, result: CovenantResult, points: Int): CovenantWeekRecord {
    return CovenantWeekRecord(week, faction, score = 0, quota = 20, activeMembers = 1, result, points, leader = false)
  }
}
