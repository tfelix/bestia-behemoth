package net.bestia.zone.faction.covenant

import net.bestia.worldgen.core.Faction
import net.bestia.zone.faction.FactionConfig
import net.bestia.zone.faction.persistence.CovenantWeekRecord
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class CovenantQuotaTest {

  private val config = FactionConfig.Covenant(quotaFloor = 20, baselineWeeks = 3, baselineMargin = 1.1, growthExponent = 0.4, maxStep = 0.25)
  private val sut = CovenantQuota(config)

  @Test
  fun `the quota is the past score per member of the last three weeks, a tenth more, times the members`() {
    // 10, 20 and 30 points per member, the oldest week does not count: 20 x 1.1 x 10 members.
    val history = listOf(week(0, 900, 10), week(1, 100, 10), week(2, 200, 10), week(3, 300, 10))

    assertEquals(220, sut.quotaFor(Faction.CHAOS, activeMembers = 10, averageMembers = 10.0, history))
  }

  @Test
  fun `a large Order needs more per member than a small one`() {
    val history = listOf(week(0, 100, 10))

    // 11 per member at an even split; twice the average asks 2^0.4 more of each member, half of it 2^0.4 less.
    assertEquals(290, sut.quotaFor(Faction.CHAOS, activeMembers = 20, averageMembers = 10.0, history))
    assertEquals(42, sut.quotaFor(Faction.CHAOS, activeMembers = 5, averageMembers = 10.0, history))
  }

  @Test
  fun `the quota moves at most a quarter from one week to the next`() {
    val idleAfterAGoodWeek = listOf(week(0, 1_000, 10), week(1, 0, 0, quota = 400))

    assertEquals(300, sut.quotaFor(Faction.CHAOS, activeMembers = 1, averageMembers = 10.0, idleAfterAGoodWeek))
  }

  @Test
  fun `without data the floor is the quota, and a fixed quota ends the tuning`() {
    assertEquals(20, sut.quotaFor(Faction.CIRCLE, activeMembers = 0, averageMembers = 0.0, emptyList()))

    val fixed = CovenantQuota(config.copy(quotaOverride = mapOf(Faction.CIRCLE to 75L)))
    assertEquals(75, fixed.quotaFor(Faction.CIRCLE, activeMembers = 10, averageMembers = 10.0, listOf(week(0, 900, 10))))
  }

  @Test
  fun `a score of 130 percent exceeds the Covenant`() {
    assertEquals(CovenantResult.MISSED, sut.resultOf(score = 99, quota = 100))
    assertEquals(CovenantResult.MET, sut.resultOf(score = 100, quota = 100))
    assertEquals(CovenantResult.EXCEEDED, sut.resultOf(score = 130, quota = 100))
  }

  private fun week(week: Int, score: Long, members: Int, quota: Long = 0): CovenantWeekRecord {
    return CovenantWeekRecord(week, Faction.CHAOS, score, quota, members, CovenantResult.FOOTHOLD, 0, leader = false)
  }
}
