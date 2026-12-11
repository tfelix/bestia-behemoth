package net.bestia.zone.cluster.link

import java.nio.BufferUnderflowException
import java.nio.ByteBuffer

object LinkHandshakeCodec {

  private const val CHALLENGE: Byte = 10
  private const val HELLO: Byte = 11
  private const val WELCOME: Byte = 12
  private const val REFUSED: Byte = 13

  fun encode(step: LinkHandshake): ByteArray {
    return when (step) {
      is LinkHandshake.Challenge -> {
        ByteBuffer.allocate(1 + Int.SIZE_BYTES + step.nonce.size).put(CHALLENGE).putInt(step.version).put(step.nonce).array()
      }

      is LinkHandshake.Hello -> {
        ByteBuffer.allocate(1 + 3 * Int.SIZE_BYTES + Long.SIZE_BYTES + step.proof.size)
          .put(HELLO)
          .putInt(step.from.nodeId).putLong(step.from.incarnation).putInt(step.to).putInt(step.stream.wireId)
          .put(step.proof)
          .array()
      }

      is LinkHandshake.Welcome -> ByteBuffer.allocate(1 + Long.SIZE_BYTES).put(WELCOME).putLong(step.incarnation).array()

      is LinkHandshake.Refused -> {
        val reason = step.reason.toByteArray(Charsets.UTF_8)
        ByteBuffer.allocate(1 + reason.size).put(REFUSED).put(reason).array()
      }
    }
  }

  /** @throws LinkProtocolException when [bytes] is no step of the handshake */
  fun decode(bytes: ByteArray): LinkHandshake {
    val buffer = ByteBuffer.wrap(bytes)

    try {
      return when (val kind = buffer.get()) {
        CHALLENGE -> LinkHandshake.Challenge(buffer.getInt(), rest(buffer))
        HELLO -> helloIn(buffer)
        WELCOME -> LinkHandshake.Welcome(buffer.getLong())
        REFUSED -> LinkHandshake.Refused(String(rest(buffer), Charsets.UTF_8))
        else -> throw LinkProtocolException("Expected a link handshake, got frame kind $kind")
      }
    } catch (_: BufferUnderflowException) {
      throw LinkProtocolException("Link handshake of ${bytes.size} bytes ends too early")
    }
  }

  private fun helloIn(buffer: ByteBuffer): LinkHandshake.Hello {
    val from = LinkPeer(buffer.getInt(), buffer.getLong())
    val to = buffer.getInt()
    val streamId = buffer.getInt()
    val stream = LinkStream.ofWireId(streamId) ?: throw LinkProtocolException("Unknown link stream $streamId")

    return LinkHandshake.Hello(from, to, stream, rest(buffer))
  }

  private fun rest(buffer: ByteBuffer): ByteArray {
    return ByteArray(buffer.remaining()).also { buffer.get(it) }
  }
}
