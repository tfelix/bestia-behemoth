package net.bestia.zone.cluster.handoff

import net.bestia.zone.util.EntityId
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream

/** What the node that was offered entities says. */
sealed interface HandoffAnswer {

  /**
   * The entities live there now.
   *
   * @property unseen per entity, the viewers of the offer that do not see it there; the sender tells them it
   *   is gone
   */
  class Taken(val unseen: Map<EntityId, LongArray>) : HandoffAnswer

  /** The ground is not that node's, or it cannot reach the node that holds the player's connection. */
  data object Refused : HandoffAnswer

  fun encode(): ByteArray {
    val bytes = ByteArrayOutputStream()
    val out = DataOutputStream(bytes)
    when (this) {
      Refused -> out.writeByte(REFUSED)
      is Taken -> {
        out.writeByte(TAKEN)
        out.writeInt(unseen.size)
        for ((entityId, accountIds) in unseen) {
          out.writeLong(entityId)
          out.writeInt(accountIds.size)
          accountIds.forEach(out::writeLong)
        }
      }
    }

    return bytes.toByteArray()
  }

  companion object {
    private const val TAKEN = 1
    private const val REFUSED = 2

    fun decode(payload: ByteArray): HandoffAnswer {
      val input = DataInputStream(ByteArrayInputStream(payload))
      if (input.readByte().toInt() != TAKEN) return Refused

      val unseen = LinkedHashMap<EntityId, LongArray>()
      repeat(input.readInt()) { unseen[input.readLong()] = LongArray(input.readInt()) { input.readLong() } }

      return Taken(unseen)
    }
  }
}
