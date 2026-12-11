package net.bestia.zone.cluster.link

import java.nio.BufferUnderflowException
import java.nio.ByteBuffer

/** Both link implementations send these bytes, so the tests of the in-memory link also test the format. */
object LinkFrameCodec {

  private const val MESSAGE: Byte = 1
  private const val REQUEST: Byte = 2
  private const val RESPONSE: Byte = 3

  private const val ANSWERED: Byte = 0
  private const val FAILED: Byte = 1

  fun encode(frame: LinkFrame): ByteArray {
    return when (frame) {
      is LinkFrame.Message -> {
        buffer(Int.SIZE_BYTES + frame.payload.size).put(MESSAGE).putInt(frame.topic.wireId).put(frame.payload).array()
      }

      is LinkFrame.Request -> {
        buffer(Long.SIZE_BYTES + Int.SIZE_BYTES + frame.payload.size)
          .put(REQUEST).putLong(frame.callId).putInt(frame.topic.wireId).put(frame.payload).array()
      }

      is LinkFrame.Response -> {
        val body = frame.failure?.toByteArray(Charsets.UTF_8) ?: frame.payload
        val outcome = if (frame.failure == null) ANSWERED else FAILED

        buffer(Long.SIZE_BYTES + 1 + body.size).put(RESPONSE).putLong(frame.callId).put(outcome).put(body).array()
      }
    }
  }

  private fun buffer(bodySize: Int): ByteBuffer {
    return ByteBuffer.allocate(1 + bodySize)
  }

  /** @throws LinkProtocolException when [bytes] is not a frame of this build */
  fun decode(bytes: ByteArray): LinkFrame {
    val buffer = ByteBuffer.wrap(bytes)

    try {
      return when (val kind = buffer.get()) {
        MESSAGE -> LinkFrame.Message(topicIn(buffer), rest(buffer))
        REQUEST -> LinkFrame.Request(buffer.getLong(), topicIn(buffer), rest(buffer))
        RESPONSE -> responseIn(buffer)
        else -> throw LinkProtocolException("Unknown link frame kind $kind")
      }
    } catch (_: BufferUnderflowException) {
      throw LinkProtocolException("Link frame of ${bytes.size} bytes ends too early")
    }
  }

  private fun responseIn(buffer: ByteBuffer): LinkFrame.Response {
    val callId = buffer.getLong()
    val failed = buffer.get() == FAILED
    val body = rest(buffer)

    return if (failed) {
      LinkFrame.Response(callId, String(body, Charsets.UTF_8), ByteArray(0))
    } else {
      LinkFrame.Response(callId, failure = null, body)
    }
  }

  private fun topicIn(buffer: ByteBuffer): LinkTopic {
    val wireId = buffer.getInt()

    return LinkTopic.ofWireId(wireId) ?: throw LinkProtocolException("Unknown link topic $wireId")
  }

  private fun rest(buffer: ByteBuffer): ByteArray {
    return ByteArray(buffer.remaining()).also { buffer.get(it) }
  }
}
