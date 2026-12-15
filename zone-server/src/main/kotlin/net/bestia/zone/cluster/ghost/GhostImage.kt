package net.bestia.zone.cluster.ghost

import net.bestia.zone.util.EntityId
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream

/**
 * An entity as its neighbour node sees it: every component that travels, as bytes.
 *
 * @property components the bytes `ComponentCodec` made, in a stable order so that an unchanged entity gives equal bytes
 */
class GhostImage(val entityId: EntityId, val components: List<ByteArray>) {

  fun encode(): ByteArray {
    val bytes = ByteArrayOutputStream(HEADER_BYTES + components.sumOf { Int.SIZE_BYTES + it.size })
    val out = DataOutputStream(bytes)
    out.writeLong(entityId)
    out.writeInt(components.size)
    for (component in components) {
      out.writeInt(component.size)
      out.write(component)
    }

    return bytes.toByteArray()
  }

  companion object {
    private const val HEADER_BYTES = Long.SIZE_BYTES + Int.SIZE_BYTES

    fun decode(payload: ByteArray): GhostImage {
      val input = DataInputStream(ByteArrayInputStream(payload))
      val entityId = input.readLong()
      val components = List(input.readInt()) { input.readNBytes(input.readInt()) }

      return GhostImage(entityId, components)
    }
  }
}
