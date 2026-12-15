package net.bestia.zone.socket

import net.bestia.protocol.EnvelopeProto.Envelope
import net.bestia.protocol.PingOuterClass
import net.bestia.zone.message.SMSG

object PongSMSG : SMSG {
  override fun toBnetEnvelope(): Envelope {
    val pong = PingOuterClass.Pong.newBuilder().build()
    return Envelope.newBuilder().setPong(pong).build()
  }
}