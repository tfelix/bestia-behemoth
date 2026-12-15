package net.bestia.zone.bestia.diary

import net.bestia.protocol.BestiaDiarySmsgProto
import net.bestia.protocol.EnvelopeProto
import net.bestia.zone.message.SMSG

/** The diary of a master's bestias, newest first, for the chat's Bestias tab. */
data class BestiaDiarySMSG(
  val lines: List<BestiaNewsSMSG>,
) : SMSG {

  override fun toBnetEnvelope(): EnvelopeProto.Envelope {
    val diary = BestiaDiarySmsgProto.BestiaDiarySMSG.newBuilder()
      .addAllLines(lines.map { it.toBnetEnvelope().bestiaNews })

    return EnvelopeProto.Envelope.newBuilder()
      .setBestiaDiary(diary)
      .build()
  }
}
