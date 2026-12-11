package net.bestia.zone.cluster.relay

import net.bestia.bnet.proto.EnvelopeProto.Envelope
import net.bestia.bnet.proto.WorldHoldSmsgProto
import net.bestia.zone.message.SMSG

data class WorldHoldSMSG(val held: Boolean) : SMSG {
  override fun toBnetEnvelope(): Envelope {
    val hold = WorldHoldSmsgProto.WorldHoldSMSG.newBuilder().setHeld(held).build()
    return Envelope.newBuilder().setWorldHold(hold).build()
  }
}
