package net.bestia.zone.faction.net

import net.bestia.bnet.proto.EnvelopeProto
import net.bestia.bnet.proto.FactionStandingSmsgProto
import net.bestia.bnet.proto.FactionStandingSmsgProto.CovenantResultId
import net.bestia.worldgen.core.Faction
import net.bestia.zone.faction.covenant.CovenantProgress
import net.bestia.zone.faction.toWireId
import net.bestia.zone.faction.covenant.CovenantResult
import net.bestia.zone.message.SMSG

/** The master's rank and the running Covenant week, for the Order window. */
data class FactionStandingSMSG(
  val faction: Faction?,
  val rank: Int,
  val rankPoints: Long,
  /** 0 at the highest rank. */
  val nextRankPoints: Long,
  val week: CovenantProgress.Week,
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
}
