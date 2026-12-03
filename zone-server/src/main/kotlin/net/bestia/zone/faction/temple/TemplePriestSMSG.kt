package net.bestia.zone.faction.temple

import net.bestia.bnet.proto.EnvelopeProto
import net.bestia.bnet.proto.TemplePriestSmsgProto
import net.bestia.zone.message.SMSG

/** What the priest of a member's own temple offers. [fortifyCoins] is 0 once the temple is fortified to the top. */
data class TemplePriestSMSG(
  val priestEntityId: Long,
  val level: Int,
  val steps: Int,
  val fortifyCoins: Long,
  /** The member gets up before this priest when it falls. */
  val boundHere: Boolean,
  val cleanseCoins: Long,
  val guards: Int,
  val guardCap: Int,
  val guardCoins: Long,
  val insightCoins: Long,
  val lastRitesCoins: Long,
) : SMSG {

  override fun toBnetEnvelope(): EnvelopeProto.Envelope {
    val offer = TemplePriestSmsgProto.TemplePriestSMSG.newBuilder()
      .setPriestEntityId(priestEntityId)
      .setLevel(level)
      .setSteps(steps)
      .setFortifyCoins(fortifyCoins)
      .setBoundHere(boundHere)
      .setCleanseCoins(cleanseCoins)
      .setGuards(guards)
      .setGuardCap(guardCap)
      .setGuardCoins(guardCoins)
      .setInsightCoins(insightCoins)
      .setLastRitesCoins(lastRitesCoins)
      .build()

    return EnvelopeProto.Envelope.newBuilder()
      .setTemplePriest(offer)
      .build()
  }
}
