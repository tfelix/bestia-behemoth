package net.bestia.zone.faction.covenant

import net.bestia.worldgen.core.Faction
import net.bestia.zone.faction.FactionConfig
import net.bestia.zone.faction.deed.CovenantWeeks
import net.bestia.zone.faction.persistence.CovenantWeekRepository
import net.bestia.zone.faction.persistence.DeedTallyRepository
import net.bestia.zone.faction.persistence.WeekMemberRepository
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

/**
 * How the three Orders do in the running Covenant week, for the Order window and the web client's Covenant Watch.
 * Off the tick: it reads the tables.
 */
@Service
class CovenantProgress(
  private val weeks: CovenantWeeks,
  private val tallies: DeedTallyRepository,
  private val members: WeekMemberRepository,
  private val records: CovenantWeekRepository,
  private val standing: CovenantStanding,
  private val config: FactionConfig,
) {

  data class Bar(val faction: Faction, val score: Long, val quota: Long, val lastWeek: CovenantResult?, val advantagePoints: Int)

  data class Week(
    val week: Int,
    val foothold: Boolean,
    val bars: List<Bar>,
    val opposedByCircle: Faction?,
    val globallyAscendant: Set<Faction>,
  )

  private val quotas = CovenantQuota(config.covenant)

  /** The quota is what the week asks with the members active so far. It is fixed when the week ends. */
  @Transactional(readOnly = true)
  fun current(): Week {
    val week = weeks.current()
    val foothold = week < config.covenant.footholdWeeks
    val scores = tallies.findByWeek(week).groupBy { it.faction }.mapValues { (_, rows) -> rows.sumOf { it.points } }
    val active = Faction.entries.associateWith { members.countByWeekAndFaction(week, it).toInt() }
    val averageMembers = active.values.average()
    val scored = records.findAll().groupBy { it.faction }

    val bars = Faction.entries.map { faction ->
      val history = scored[faction].orEmpty().filter { it.week < week }.sortedBy { it.week }
      val quota = if (foothold) 0 else quotas.quotaFor(faction, active.getValue(faction), averageMembers, history)
      Bar(faction, scores[faction] ?: 0, quota, history.lastOrNull()?.result, history.sumOf { it.advantagePoints })
    }

    return Week(week, foothold, bars, standing.opposedByCircle(), Faction.entries.filter(standing::isGloballyAscendant).toSet())
  }
}
