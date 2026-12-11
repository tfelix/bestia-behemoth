package net.bestia.zone.ecs.codec

import net.bestia.zone.ecs.core.Component

/**
 * Turns a component into bytes and back with all of its state, private fields included. The copy is what the
 * original was, except for its dirty flags: it starts dirty, as every new component does.
 */
object ComponentCodec {

  fun encode(component: Component): ByteArray {
    return ValueCodec.encode(component)
  }

  fun decode(bytes: ByteArray): Component {
    val value = ValueCodec.decode(bytes)

    return value as? Component ?: error("${value?.javaClass?.name} was sent as a component and is none")
  }
}
