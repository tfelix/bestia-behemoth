package net.bestia.zone.ecs.codec

import net.bestia.zone.ecs.core.DirtyFlag
import org.springframework.objenesis.ObjenesisStd
import java.awt.Color
import java.io.DataInputStream
import java.time.Duration
import java.time.Instant

/** Reads what [ValueWriter] wrote. An object is made without its constructor, then its fields are set. */
internal class ValueReader(private val input: DataInputStream) {

  fun read(): Any? {
    return when (val tag = input.readUnsignedByte()) {
      Tag.NULL -> null
      Tag.BOOLEAN -> input.readBoolean()
      Tag.BYTE -> input.readByte()
      Tag.SHORT -> input.readShort()
      Tag.INT -> input.readInt()
      Tag.LONG -> input.readLong()
      Tag.FLOAT -> input.readFloat()
      Tag.DOUBLE -> input.readDouble()
      Tag.CHAR -> input.readChar()
      Tag.STRING -> input.readUTF()
      Tag.INSTANT -> Instant.ofEpochSecond(input.readLong(), input.readInt().toLong())
      Tag.DURATION -> Duration.ofSeconds(input.readLong(), input.readInt().toLong())
      Tag.ENUM -> readEnum()
      Tag.COLOR -> Color(input.readInt(), true)
      Tag.BOOLEANS -> BooleanArray(input.readInt()) { input.readBoolean() }
      Tag.BYTES -> ByteArray(input.readInt()).also(input::readFully)
      Tag.INTS -> IntArray(input.readInt()) { input.readInt() }
      Tag.LONGS -> LongArray(input.readInt()) { input.readLong() }
      Tag.FLOATS -> FloatArray(input.readInt()) { input.readFloat() }
      Tag.DOUBLES -> DoubleArray(input.readInt()) { input.readDouble() }
      Tag.LIST -> readElements(default = ::ArrayList)
      Tag.SET -> readElements(default = ::LinkedHashSet)
      Tag.MAP -> readMap()
      Tag.STRUCT -> readStruct()
      Tag.SINGLETON -> checkNotNull(CodecTypes.singletonOf(structClass(input.readUTF())))
      else -> error("Unknown value tag $tag")
    }
  }

  private fun readEnum(): Any {
    val type = Class.forName(input.readUTF())
    val name = input.readUTF()
    check(type.isEnum) { "${type.name} was sent as an enum and is none here" }

    return type.enumConstants.first { (it as Enum<*>).name == name }
  }

  @Suppress("UNCHECKED_CAST")
  private fun readElements(default: () -> MutableCollection<Any?>): MutableCollection<Any?> {
    val elements = CodecTypes.emptyCollectionOf(input.readUTF()) as? MutableCollection<Any?> ?: default()
    repeat(input.readInt()) { elements.add(read()) }

    return elements
  }

  @Suppress("UNCHECKED_CAST")
  private fun readMap(): MutableMap<Any?, Any?> {
    val map = CodecTypes.emptyCollectionOf(input.readUTF()) as? MutableMap<Any?, Any?> ?: LinkedHashMap()
    repeat(input.readInt()) { map[read()] = read() }

    return map
  }

  private fun readStruct(): Any {
    val type = structClass(input.readUTF())
    val instance = OBJENESIS.newInstance(type)
    val fields = CodecTypes.fieldsOf(type).associateBy { it.name }

    repeat(input.readUnsignedShort()) {
      val name = input.readUTF()
      val value = read()
      // A field the sender has and this build does not is dropped: the two may differ by one release.
      fields[name]?.set(instance, value)
    }
    CodecTypes.dirtyFlagsOf(type).forEach { it.set(instance, DirtyFlag()) }

    return instance
  }

  private fun structClass(name: String): Class<*> {
    val type = Class.forName(name)
    check(CodecTypes.isStruct(type)) { "$name was sent by another node and is not a class a node accepts" }

    return type
  }

  private companion object {
    val OBJENESIS = ObjenesisStd(true)
  }
}
