package net.bestia.zone.cluster.harness

import net.bestia.zone.cluster.link.NodeLink
import org.springframework.context.ConfigurableApplicationContext

/** One zone of a [TwoNodes] cluster: a whole Spring context with its own world and tick. */
class ZoneNode(val nodeId: Int, val context: ConfigurableApplicationContext) {

  val link: NodeLink
    get() {
      return bean()
    }

  inline fun <reified T : Any> bean(): T {
    return context.getBean(T::class.java)
  }
}
