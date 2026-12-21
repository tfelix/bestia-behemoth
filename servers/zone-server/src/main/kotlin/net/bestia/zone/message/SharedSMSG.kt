package net.bestia.zone.message

import net.bestia.protocol.EnvelopeProto

/**
 * [message] on its way to several accounts: built and serialised at most once, by the first of them that is
 * still connected.
 */
class SharedSMSG(private val message: SMSG) : SMSG {

  private val envelope: EnvelopeProto.Envelope by lazy { message.toBnetEnvelope() }

  /** The serialised envelope. Shared, so never write to it. */
  val encoded: ByteArray by lazy { envelope.toByteArray() }

  override fun toBnetEnvelope(): EnvelopeProto.Envelope {
    return envelope
  }
}
