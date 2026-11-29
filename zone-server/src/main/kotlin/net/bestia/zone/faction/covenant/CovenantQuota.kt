package net.bestia.zone.faction.covenant

import net.bestia.worldgen.core.Faction
import net.bestia.zone.faction.FactionConfig
import net.bestia.zone.faction.persistence.CovenantWeekRecord
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToLong

/**
 * An Order's quota for a week: its own past score per active member, a little more, times its active members. It
 * grows a little faster than the membership, so the smaller Order is the easier one to serve.
 */
class CovenantQuota(private val config: FactionConfig.Covenant) {

  /** [history] holds the Order's past weeks, oldest first. [averageMembers] is over all three Orders. */
  fun quotaFor(faction: Faction, activeMembers: Int, averageMembers: Double, history: List<CovenantWeekRecord>): Long {
    config.quotaOverride[faction]?.let { return it }

    val perMember = history
      .filter { it.activeMembers > 0 }
      .takeLast(config.baselineWeeks)
      .map { it.score.toDouble() / it.activeMembers }
    val baseline = if (perMember.isEmpty()) 0.0 else perMember.average() * config.baselineMargin
    val share = if (averageMembers > 0) activeMembers / averageMembers else 1.0
    val tuned = baseline * activeMembers * share.pow(config.growthExponent)

    // Without a step limit, an Order could idle for a few weeks to lower its own bar.
    val last = history.lastOrNull { it.quota > 0 }?.quota
    val stepped = if (last == null) tuned else tuned.coerceIn(last * (1 - config.maxStep), last * (1 + config.maxStep))

    return max(stepped.roundToLong(), config.quotaFloor)
  }

  fun resultOf(score: Long, quota: Long): CovenantResult {
    return when {
      score >= quota * config.exceededAt -> CovenantResult.EXCEEDED
      score >= quota -> CovenantResult.MET
      else -> CovenantResult.MISSED
    }
  }
}
