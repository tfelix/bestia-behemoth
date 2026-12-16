package net.bestia.zone.cluster.handoff

import net.bestia.zone.ecs.codec.EntityImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream

/**
 * Entities on their way to the node whose ground they stand on: one alone, or a master with its bestias.
 *
 * @property chunkX the chunk column the first of them stands in, so the receiver can refuse before it builds
 *   anything
 * @property session set when a player in play travels: the first traveller is its master
 */
class HandoffOffer(
  val travellers: List<Traveller>,
  val chunkX: Int,
  val chunkY: Int,
  val session: SessionImage? = null,
) {

  fun encode(): ByteArray {
    val bytes = ByteArrayOutputStream()
    val out = DataOutputStream(bytes)
    out.writeInt(chunkX)
    out.writeInt(chunkY)
    out.writeInt(travellers.size)
    for (traveller in travellers) {
      out.writeInt(traveller.viewers.size)
      traveller.viewers.forEach(out::writeLong)
      traveller.image.writeTo(out)
    }
    out.writeBoolean(session != null)
    session?.writeTo(out)

    return bytes.toByteArray()
  }

  companion object {
    fun decode(payload: ByteArray): HandoffOffer {
      val input = DataInputStream(ByteArrayInputStream(payload))
      val chunkX = input.readInt()
      val chunkY = input.readInt()
      val travellers = List(input.readInt()) {
        val viewers = LongArray(input.readInt()) { input.readLong() }
        Traveller(EntityImage.readFrom(input), viewers)
      }
      val session = if (input.readBoolean()) SessionImage.readFrom(input) else null

      return HandoffOffer(travellers, chunkX, chunkY, session)
    }
  }
}
