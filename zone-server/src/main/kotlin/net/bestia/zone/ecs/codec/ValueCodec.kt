package net.bestia.zone.ecs.codec

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream

/** Any value a component may hold, as bytes and back. Refuses what means nothing on another node. */
object ValueCodec {

  fun encode(value: Any?): ByteArray {
    val bytes = ByteArrayOutputStream()
    DataOutputStream(bytes).use { ValueWriter(it).write(value) }

    return bytes.toByteArray()
  }

  fun decode(bytes: ByteArray): Any? {
    return DataInputStream(ByteArrayInputStream(bytes)).use { ValueReader(it).read() }
  }
}
