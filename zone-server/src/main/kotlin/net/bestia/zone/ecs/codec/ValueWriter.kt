package net.bestia.zone.ecs.codec

import java.awt.Color
import java.io.DataOutputStream
import java.time.Duration
import java.time.Instant

/**
 * Writes a value with everything it holds, field by field. Each value names its class, so a field declared
 * as an interface comes back as what it was.
 */
internal class ValueWriter(private val out: DataOutputStream) {

  fun write(value: Any?) {
    write(value, depth = 0)
  }

  private fun write(value: Any?, depth: Int) {
    // A value that holds itself would never end. Component state is a tree, and a shallow one.
    check(depth < MAX_DEPTH) { "Value is nested deeper than $MAX_DEPTH: it probably holds itself" }

    when (value) {
      null -> out.writeByte(Tag.NULL)
      is Boolean -> { out.writeByte(Tag.BOOLEAN); out.writeBoolean(value) }
      is Byte -> { out.writeByte(Tag.BYTE); out.writeByte(value.toInt()) }
      is Short -> { out.writeByte(Tag.SHORT); out.writeShort(value.toInt()) }
      is Int -> { out.writeByte(Tag.INT); out.writeInt(value) }
      is Long -> { out.writeByte(Tag.LONG); out.writeLong(value) }
      is Float -> { out.writeByte(Tag.FLOAT); out.writeFloat(value) }
      is Double -> { out.writeByte(Tag.DOUBLE); out.writeDouble(value) }
      is Char -> { out.writeByte(Tag.CHAR); out.writeChar(value.code) }
      is String -> { out.writeByte(Tag.STRING); out.writeUTF(value) }
      is Instant -> { out.writeByte(Tag.INSTANT); out.writeLong(value.epochSecond); out.writeInt(value.nano) }
      is Duration -> { out.writeByte(Tag.DURATION); out.writeLong(value.seconds); out.writeInt(value.nano) }
      is Color -> { out.writeByte(Tag.COLOR); out.writeInt(value.rgb) }
      is Enum<*> -> { out.writeByte(Tag.ENUM); out.writeUTF(value.declaringJavaClass.name); out.writeUTF(value.name) }
      is BooleanArray -> { out.writeByte(Tag.BOOLEANS); out.writeInt(value.size); value.forEach(out::writeBoolean) }
      is ByteArray -> { out.writeByte(Tag.BYTES); out.writeInt(value.size); out.write(value) }
      is IntArray -> { out.writeByte(Tag.INTS); out.writeInt(value.size); value.forEach(out::writeInt) }
      is LongArray -> { out.writeByte(Tag.LONGS); out.writeInt(value.size); value.forEach(out::writeLong) }
      is FloatArray -> { out.writeByte(Tag.FLOATS); out.writeInt(value.size); value.forEach(out::writeFloat) }
      is DoubleArray -> { out.writeByte(Tag.DOUBLES); out.writeInt(value.size); value.forEach(out::writeDouble) }
      is Map<*, *> -> writeMap(value, depth)
      is Set<*> -> writeElements(Tag.SET, value, depth)
      is Collection<*> -> writeElements(Tag.LIST, value, depth)
      else -> writeStruct(value, depth)
    }
  }

  private fun writeElements(tag: Int, elements: Collection<*>, depth: Int) {
    out.writeByte(tag)
    out.writeUTF(CodecTypes.collectionNameOf(elements))
    out.writeInt(elements.size)
    elements.forEach { write(it, depth + 1) }
  }

  private fun writeMap(map: Map<*, *>, depth: Int) {
    out.writeByte(Tag.MAP)
    out.writeUTF(CodecTypes.collectionNameOf(map))
    out.writeInt(map.size)
    for ((key, value) in map) {
      write(key, depth + 1)
      write(value, depth + 1)
    }
  }

  private fun writeStruct(value: Any, depth: Int) {
    val type = value.javaClass
    require(CodecTypes.isStruct(type)) { "${type.name} cannot be handed to another node" }
    CodecTypes.markToStayOf(type)?.let { throw EntityStaysException(type, it.reason) }

    if (CodecTypes.singletonOf(type) != null) {
      out.writeByte(Tag.SINGLETON)
      out.writeUTF(type.name)
      return
    }

    val fields = CodecTypes.fieldsOf(type)
    out.writeByte(Tag.STRUCT)
    out.writeUTF(type.name)
    out.writeShort(fields.size)
    for (field in fields) {
      out.writeUTF(field.name)
      write(field.get(value), depth + 1)
    }
  }

  private companion object {
    const val MAX_DEPTH = 32
  }
}
