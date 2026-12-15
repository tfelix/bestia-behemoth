package net.bestia.zone.master

import net.bestia.zone.message.SMSG
import net.bestia.protocol.EnvelopeProto
import net.bestia.protocol.OperationSuccessProto

object MasterDeletedSMSG : SMSG {

  override fun toBnetEnvelope(): EnvelopeProto.Envelope {
    val opSuccess = OperationSuccessProto.OperationSuccess.newBuilder()
      .setCode(OperationSuccessProto.OpSuccess.MASTER_DELETED)

    return EnvelopeProto.Envelope.newBuilder()
      .setOperationSuccess(opSuccess)
      .build()
  }
}
