package net.bestia.zone.cluster.handoff

import java.nio.ByteBuffer

/** What the node that was offered an entity says. */
sealed interface HandoffAnswer {

  /**
   * The entity lives there now.
   *
   * @property unseen the viewers of the offer that do not see the entity there; the sender tells them it is gone
   */
  class Taken(val unseen: LongArray) : HandoffAnswer

  /** The ground the entity stands on is not that node's. */
  data object NotMyGround : HandoffAnswer

  fun encode(): ByteArray {
    return when (this) {
      is Taken -> ByteBuffer.allocate(1 + Int.SIZE_BYTES + unseen.size * Long.SIZE_BYTES)
        .put(TAKEN).putInt(unseen.size).also { buffer -> unseen.forEach(buffer::putLong) }.array()

      NotMyGround -> byteArrayOf(NOT_MY_GROUND)
    }
  }

  companion object {
    private const val TAKEN: Byte = 1
    private const val NOT_MY_GROUND: Byte = 2

    fun decode(payload: ByteArray): HandoffAnswer {
      val buffer = ByteBuffer.wrap(payload)

      return when (buffer.get()) {
        TAKEN -> Taken(LongArray(buffer.int) { buffer.long })
        else -> NotMyGround
      }
    }
  }
}
