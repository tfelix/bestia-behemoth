package net.bestia.zone.faction.covenant

import net.bestia.worldgen.core.Faction
import net.bestia.zone.faction.FactionConfig
import net.bestia.zone.faction.persistence.CovenantWeekRecord
import net.bestia.zone.faction.persistence.CovenantWeekRepository
import net.bestia.zone.faction.persistence.DeedTallyRepository
import net.bestia.zone.faction.persistence.WeekMemberRepository
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

/** Scores one Covenant week for all three Orders: score, quota, result, Advantage Points and the week's leader. */
@Service
class CovenantScoring(
  private val tallies: DeedTallyRepository,
  private val members: WeekMemberRepository,
  private val records: CovenantWeekRepository,
  private val config: FactionConfig,
) {

  private val quotas = CovenantQuota(config.covenant)

  @Transactional
  fun score(week: Int) {
    val scores = tallies.findByWeek(week).groupBy { it.faction }.mapValues { (_, rows) -> rows.sumOf { it.points } }
    val active = Faction.entries.associateWith { members.countByWeekAndFaction(week, it).toInt() }
    if (week < config.covenant.footholdWeeks) {
      records.saveAll(Faction.entries.map { footholdRecord(week, it, scores[it] ?: 0, active.getValue(it)) })
      return
    }

    val averageMembers = active.values.average()
    val quotaOf = Faction.entries.associateWith { faction ->
      val history = records.findByFactionAndWeekLessThanOrderByWeek(faction, week)
      quotas.quotaFor(faction, active.getValue(faction), averageMembers, history)
    }
    val shareOf = Faction.entries.associateWith { (scores[it] ?: 0).toDouble() / quotaOf.getValue(it) }
    val leader = soleBest(shareOf)

    records.saveAll(
      Faction.entries.map { faction ->
        val score = scores[faction] ?: 0
        val result = quotas.resultOf(score, quotaOf.getValue(faction))
        CovenantWeekRecord(
          week, faction, score, quotaOf.getValue(faction), active.getValue(faction), result,
          config.covenant.advantagePointsFor(result), leader = faction == leader,
        )
      }
    )
  }

  private fun footholdRecord(week: Int, faction: Faction, score: Long, active: Int): CovenantWeekRecord {
    return CovenantWeekRecord(week, faction, score, quota = 0, active, CovenantResult.FOOTHOLD, 0, leader = false)
  }

  /** Nobody leads a week two Orders share at the top. */
  private fun soleBest(shareOf: Map<Faction, Double>): Faction? {
    val best = shareOf.values.max()
    return shareOf.filterValues { it == best }.keys.singleOrNull()
  }
}
