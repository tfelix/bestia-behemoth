package net.bestia.zone.message

import net.bestia.protocol.EnvelopeProto

/**
 * [message] on its way to several accounts: built and serialised at most once. Built by the sender, because a message
 * may read what the game goes on changing; serialised by the first connection's thread that needs the bytes.
 */
class SharedSMSG(private val message: SMSG) : SMSG {

  private val envelope: EnvelopeProto.Envelope by lazy { message.toBnetEnvelope() }

  /** The serialised envelope. Shared, so never write to it. */
  val encoded: ByteArray by lazy { envelope.toByteArray() }

  override fun toBnetEnvelope(): EnvelopeProto.Envelope {
    return envelope
  }
}
