package net.bestia.zone.ecs.codec

import java.io.DataInputStream
import java.io.DataOutputStream
import net.bestia.zone.util.EntityId

/**
 * An entity as it travels to another node.
 *
 * @param components the bytes of each component that is carried as it is
 * @param luggage per class name of a [PackedForHandover] component, the bytes its porter packed
 * @param leftBehind class names of the components that stayed, for the log of whoever sent it
 */
class EntityImage(
  val id: EntityId,
  val components: List<ByteArray>,
  val luggage: Map<String, ByteArray>,
  val leftBehind: List<String>,
) {

  /** For the link. [leftBehind] does not travel: it means something to the sender only. */
  fun writeTo(out: DataOutputStream) {
    out.writeLong(id)
    out.writeInt(components.size)
    for (component in components) {
      out.writeInt(component.size)
      out.write(component)
    }
    out.writeInt(luggage.size)
    for ((type, packed) in luggage) {
      out.writeUTF(type)
      out.writeInt(packed.size)
      out.write(packed)
    }
  }

  companion object {
    fun readFrom(input: DataInputStream): EntityImage {
      val id = input.readLong()
      val components = List(input.readInt()) { input.readNBytes(input.readInt()) }
      val luggage = LinkedHashMap<String, ByteArray>()
      repeat(input.readInt()) { luggage[input.readUTF()] = input.readNBytes(input.readInt()) }

      return EntityImage(id, components, luggage, leftBehind = emptyList())
    }
  }
}
