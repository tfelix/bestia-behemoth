package net.bestia.zone.quest.net

import net.bestia.protocol.EnvelopeProto
import net.bestia.protocol.QuestLogSmsgProto
import net.bestia.zone.message.SMSG
import net.bestia.zone.quest.QuestView
import net.bestia.zone.quest.toProto

data class QuestLogSMSG(
  val quests: List<QuestView>,
) : SMSG {

  override fun toBnetEnvelope(): EnvelopeProto.Envelope {
    return EnvelopeProto.Envelope.newBuilder()
      .setQuestLog(QuestLogSmsgProto.QuestLogSMSG.newBuilder().addAllQuests(quests.map { it.toProto() }))
      .build()
  }
}
