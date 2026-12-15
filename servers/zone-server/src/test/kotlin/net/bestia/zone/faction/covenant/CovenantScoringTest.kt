package net.bestia.zone.faction.covenant

import net.bestia.worldgen.core.Faction
import net.bestia.zone.faction.deed.FactionDeed
import net.bestia.zone.faction.persistence.CovenantWeekRepository
import net.bestia.zone.faction.persistence.DeedTally
import net.bestia.zone.faction.persistence.DeedTallyRepository
import net.bestia.zone.faction.persistence.WeekMember
import net.bestia.zone.faction.persistence.WeekMemberRepository
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.test.context.ActiveProfiles
import kotlin.test.assertEquals

/** Against the real tables, so the repository queries are proven too. The test profile keeps a two-week Foothold. */
@SpringBootTest
@ActiveProfiles("no-socket", "test")
class CovenantScoringTest {

  @Autowired
  private lateinit var sut: CovenantScoring

  @Autowired
  private lateinit var tallies: DeedTallyRepository

  @Autowired
  private lateinit var members: WeekMemberRepository

  @Autowired
  private lateinit var records: CovenantWeekRepository

  @BeforeEach
  @AfterEach
  fun clean() {
    tallies.deleteAll()
    members.deleteAll()
    records.deleteAll()
  }

  @Test
  fun `a Foothold week sets no quota and pays no Advantage Points, but keeps the score`() {
    tally(FactionDeed.RIFT_SEALED, week = 0, points = 30)
    member(week = 0, Faction.ETERNITY, masterId = 1)

    sut.score(0)

    val eternity = records.findByWeek(0).single { it.faction == Faction.ETERNITY }
    assertEquals(listOf(30L, 0L, 1), listOf(eternity.score, eternity.quota, eternity.activeMembers.toLong()))
    assertEquals(CovenantResult.FOOTHOLD to 0, eternity.result to eternity.advantagePoints)
    assertEquals(3, records.findByWeek(0).size)
  }

  @Test
  fun `after the Foothold each Order is scored against its own quota and the furthest one leads`() {
    // Last week Eternity scored 30 with one member and Chaos 20 with one: quotas 33 and 22.
    listOf(FactionDeed.RIFT_SEALED to 30L, FactionDeed.RIFT_KINDLED to 20L).forEach { (deed, points) ->
      tally(deed, week = 1, points = points)
      member(week = 1, deed.faction!!, masterId = deed.ordinal.toLong())
    }
    sut.score(1)
    // One member each this week, so no Order is larger than the average. The Circle has no past: its floor, 20.
    tally(FactionDeed.RIFT_SEALED, week = 2, points = 34)
    tally(FactionDeed.RIFT_KINDLED, week = 2, points = 30)
    tally(FactionDeed.RIFT_TEMPERED, week = 2, points = 5)
    Faction.entries.forEach { member(week = 2, it, masterId = it.ordinal.toLong()) }

    sut.score(2)

    val byOrder = records.findByWeek(2).associateBy { it.faction }
    assertEquals(CovenantResult.MET to 2, byOrder.getValue(Faction.ETERNITY).let { it.result to it.advantagePoints })
    assertEquals(CovenantResult.EXCEEDED to 3, byOrder.getValue(Faction.CHAOS).let { it.result to it.advantagePoints })
    assertEquals(CovenantResult.MISSED to 1, byOrder.getValue(Faction.CIRCLE).let { it.result to it.advantagePoints })
    assertEquals(setOf(Faction.CHAOS), byOrder.values.filter { it.leader }.map { it.faction }.toSet())
  }

  private fun tally(deed: FactionDeed, week: Int, points: Long) {
    tallies.save(DeedTally(deed.faction!!, deed, provinceIndex = 1, week = week, points = points))
  }

  private fun member(week: Int, faction: Faction, masterId: Long) {
    members.save(WeekMember(week, faction, masterId))
  }
}
