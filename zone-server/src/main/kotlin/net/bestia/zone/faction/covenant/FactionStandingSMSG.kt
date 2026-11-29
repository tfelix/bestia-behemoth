package net.bestia.zone.faction.covenant

import net.bestia.bnet.proto.EnvelopeProto
import net.bestia.bnet.proto.FactionStandingSmsgProto
import net.bestia.bnet.proto.FactionStandingSmsgProto.CovenantResultId
import net.bestia.worldgen.core.Faction
import net.bestia.zone.faction.FactionConfig
import net.bestia.zone.faction.toWireId
import net.bestia.zone.identity.ecs.FactionMembership
import net.bestia.zone.message.SMSG

/** The master's rank and the running Covenant week, for the Order window. */
data class FactionStandingSMSG(
  val faction: Faction?,
  val rank: Int,
  val rankPoints: Long,
  /** 0 at the highest rank. */
  val nextRankPoints: Long,
  val week: CovenantProgress.Week,
  /** Where the world stands against its life span, in percent; 0 unless World Gauge or True Hour read it. */
  val tPercent: Int = 0,
) : SMSG {

  override fun toBnetEnvelope(): EnvelopeProto.Envelope {
    val message = FactionStandingSmsgProto.FactionStandingSMSG.newBuilder()
      .setFaction(faction.toWireId())
      .setRank(rank)
      .setRankPoints(rankPoints)
      .setNextRankPoints(nextRankPoints)
      .setWeek(week.week)
      .setFoothold(week.foothold)
      .setCircleOpposes(week.opposedByCircle.toWireId())
      .setTPercent(tPercent)
    week.globallyAscendant.forEach { message.addAscendant(it.toWireId()) }
    for (bar in week.bars) {
      message.addBars(
        FactionStandingSmsgProto.CovenantBar.newBuilder()
          .setFaction(bar.faction.toWireId())
          .setScore(bar.score)
          .setQuota(bar.quota)
          .setLastWeek(wireIdOf(bar.lastWeek))
          .setAdvantagePoints(bar.advantagePoints)
      )
    }

    return EnvelopeProto.Envelope.newBuilder()
      .setFactionStanding(message)
      .build()
  }

  private fun wireIdOf(result: CovenantResult?): CovenantResultId {
    return when (result) {
      null -> CovenantResultId.COVENANT_NONE
      CovenantResult.FOOTHOLD -> CovenantResultId.COVENANT_FOOTHOLD
      CovenantResult.MISSED -> CovenantResultId.COVENANT_MISSED
      CovenantResult.MET -> CovenantResultId.COVENANT_MET
      CovenantResult.EXCEEDED -> CovenantResultId.COVENANT_EXCEEDED
    }
  }

  companion object {
    /** The standing of the master with [membership]; rank and the next rank's points only for a sworn one. */
    fun of(membership: FactionMembership, config: FactionConfig, week: CovenantProgress.Week, tPercent: Int = 0): FactionStandingSMSG {
      val rank = if (membership.isSworn) config.rankFor(membership.rankPoints) else 0
      val nextRankPoints = if (membership.isSworn) config.rankPoints.getOrNull(rank) ?: 0 else 0

      return FactionStandingSMSG(membership.faction, rank, membership.rankPoints, nextRankPoints, week, tPercent)
    }
  }
}
