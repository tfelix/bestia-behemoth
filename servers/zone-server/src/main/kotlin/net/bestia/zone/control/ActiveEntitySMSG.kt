package net.bestia.zone.control

import net.bestia.protocol.ActiveEntitySmsgProto
import net.bestia.protocol.EnvelopeProto
import net.bestia.zone.message.SMSG
import net.bestia.zone.util.EntityId

data class ActiveEntitySMSG(
  val entityId: EntityId
) : SMSG {

  override fun toBnetEnvelope(): EnvelopeProto.Envelope {
    val active = ActiveEntitySmsgProto.ActiveEntitySMSG.newBuilder()
      .setEntityId(entityId)

    return EnvelopeProto.Envelope.newBuilder()
      .setActiveEntity(active)
      .build()
  }
}
