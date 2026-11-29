package net.bestia.zone.faction.covenant

import net.bestia.worldgen.core.Faction
import net.bestia.zone.faction.FactionConfig
import net.bestia.zone.faction.persistence.CovenantWeekRecord
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

/** How the world's end pays the Orders and who wins it, see factions.md#the-world-end-tally. */
class CovenantFinale(private val config: FactionConfig.Covenant) {

  data class Outcome(val totals: Map<Faction, Int>, val tallies: Map<Faction, Int>, val winner: Faction)

  /**
   * [records] are all scored weeks of the world. [tPercent] is where the world ended against its life span.
   * [members] decides a tie, [seed] the last one.
   */
  fun of(records: List<CovenantWeekRecord>, tPercent: Int, members: Map<Faction, Long>, seed: Long): Outcome {
    val t = min(tPercent, MAX_T)
    val byOrder = records.groupBy { it.faction }
    val tallies = Faction.entries.associateWith { faction ->
      val weeks = byOrder[faction].orEmpty().sortedBy { it.week }
      if (keptWatch(weeks)) tallyOf(faction, t) else 0
    }
    val banked = Faction.entries.associateWith { byOrder[it].orEmpty().sumOf { week -> week.advantagePoints } }
    val raw = Faction.entries.associateWith { banked.getValue(it) + tallies.getValue(it) }
    val floor = ceil(raw.values.max() * config.catchUpShare).toInt()
    val totals = raw.mapValues { (_, total) -> max(total, floor) }

    val metWeeks = Faction.entries.associateWith { byOrder[it].orEmpty().count(::met) }
    val seededDraw = Random(seed).nextInt()
    val winner = Faction.entries.sortedWith(
      compareByDescending<Faction> { totals.getValue(it) }
        .thenByDescending { tallies.getValue(it) }
        .thenByDescending { metWeeks.getValue(it) }
        .thenBy { members[it] ?: 0 }
        .thenBy { (it.ordinal + seededDraw).mod(Faction.entries.size) }
    ).first()

    return Outcome(totals, tallies, winner)
  }

  /** The Neglect Clause: a world that fell over while an Order looked away pays that Order no tally. */
  private fun keptWatch(weeks: List<CovenantWeekRecord>): Boolean {
    return weeks.takeLast(config.neglectWeeks).count(::met) >= config.neglectMet
  }

  private fun met(week: CovenantWeekRecord): Boolean {
    return week.result == CovenantResult.MET || week.result == CovenantResult.EXCEEDED
  }

  private fun tallyOf(faction: Faction, t: Int): Int {
    return when (faction) {
      Faction.CHAOS -> min(SIDE_MAX, max(0, LIFE_SPAN - t))
      Faction.ETERNITY -> min(SIDE_MAX, max(0, t - LIFE_SPAN))
      Faction.CIRCLE -> max(0.0, CIRCLE_MAX - CIRCLE_SLOPE * abs(t - LIFE_SPAN)).toInt()
    }
  }

  private companion object {
    const val MAX_T = 150
    const val LIFE_SPAN = 100
    const val SIDE_MAX = 40
    const val CIRCLE_MAX = 50.0
    const val CIRCLE_SLOPE = 2.5
  }
}
