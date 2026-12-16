package net.bestia.zone.cluster.handoff

import net.bestia.zone.ecs.codec.EntityImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream

/**
 * An entity on its way to the node whose ground it stands on.
 *
 * @property chunkX the chunk column it stands in, so the receiver can refuse before it builds anything
 * @property viewers the accounts that see the entity now and were not told it left
 */
class HandoffOffer(val image: EntityImage, val chunkX: Int, val chunkY: Int, val viewers: LongArray) {

  fun encode(): ByteArray {
    val bytes = ByteArrayOutputStream()
    val out = DataOutputStream(bytes)
    out.writeInt(chunkX)
    out.writeInt(chunkY)
    out.writeInt(viewers.size)
    viewers.forEach(out::writeLong)
    image.writeTo(out)

    return bytes.toByteArray()
  }

  companion object {
    fun decode(payload: ByteArray): HandoffOffer {
      val input = DataInputStream(ByteArrayInputStream(payload))
      val chunkX = input.readInt()
      val chunkY = input.readInt()
      val viewers = LongArray(input.readInt()) { input.readLong() }

      return HandoffOffer(EntityImage.readFrom(input), chunkX, chunkY, viewers)
    }
  }
}
