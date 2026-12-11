package net.bestia.zone.ecs.codec

import net.bestia.zone.ecs.core.Component
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream

/**
 * Turns a component into bytes and back with all of its state, private fields included. The copy is what the
 * original was, except for its dirty flags: it starts dirty, as every new component does.
 */
object ComponentCodec {

  fun encode(component: Component): ByteArray {
    val bytes = ByteArrayOutputStream()
    DataOutputStream(bytes).use { ValueWriter(it).write(component) }

    return bytes.toByteArray()
  }

  fun decode(bytes: ByteArray): Component {
    val value = DataInputStream(ByteArrayInputStream(bytes)).use { ValueReader(it).read() }

    return value as? Component ?: error("${value?.javaClass?.name} was sent as a component and is none")
  }
}
