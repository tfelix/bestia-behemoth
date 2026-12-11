package net.bestia.zone.cluster.link

import org.apache.fory.Fory
import org.apache.fory.ThreadSafeFory
import org.apache.fory.resolver.SharedRegistry

/**
 * The bytes of a [LinkFrame] or a [LinkHandshake] step. Both link implementations send them, so the tests of the
 * in-memory link also test the format. Only the classes registered here are read: a payload stays opaque bytes.
 */
object LinkWire {

  fun encode(frame: LinkFrame): ByteArray {
    return FORY.serialize(frame)
  }

  fun encode(step: LinkHandshake): ByteArray {
    return FORY.serialize(step)
  }

  /** @throws LinkProtocolException when [bytes] is not a frame of this build */
  fun frameOf(bytes: ByteArray): LinkFrame {
    return read(bytes) as? LinkFrame ?: throw LinkProtocolException("Expected a link frame")
  }

  /** @throws LinkProtocolException when [bytes] is no step of the handshake */
  fun stepOf(bytes: ByteArray): LinkHandshake {
    return read(bytes) as? LinkHandshake ?: throw LinkProtocolException("Expected a link handshake")
  }

  /**
   * Writes and reads one of each kind once. Fory sets itself up on first use, which takes longer than a call may
   * wait, so a link does this when it is made rather than on its first frame.
   */
  fun warmUp() {
    val samples = listOf(
      LinkFrame.Message(LinkTopic.ECHO, NOTHING), LinkFrame.Request(0, LinkTopic.ECHO, NOTHING), LinkFrame.Response(0, null, NOTHING),
    )
    samples.forEach { frameOf(encode(it)) }
    stepOf(encode(LinkHandshake.Hello(LinkPeer(0, 0), 0, LinkStream.CALLS, NOTHING)))
  }

  private fun read(bytes: ByteArray): Any? {
    return try {
      FORY.deserialize(bytes)
    } catch (e: RuntimeException) {
      // Fory throws more than its own exceptions on bytes it did not write.
      throw LinkProtocolException("Link bytes of ${bytes.size} are not of this build: ${e.message}")
    }
  }

  private val FORY: ThreadSafeFory = Fory.builder()
    .withXlang(false)
    .requireClassRegistration(true)
    .withSharedRegistry(SharedRegistry())
    .buildThreadSafeFory()
    .also { fory ->
      // Ids are part of the format between nodes of one build only, see `LinkHandshake.VERSION`.
      listOf(
        LinkPeer::class, LinkTopic::class, LinkStream::class,
        LinkFrame.Message::class, LinkFrame.Request::class, LinkFrame.Response::class,
        LinkHandshake.Challenge::class, LinkHandshake.Hello::class, LinkHandshake.Welcome::class, LinkHandshake.Refused::class,
      ).forEachIndexed { index, type -> fory.register(type.java, FIRST_ID + index) }
    }

  private val NOTHING = ByteArray(0)

  /** Clear of the ids Fory keeps for its own types. */
  private const val FIRST_ID = 300
}
