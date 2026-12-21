package net.bestia.zone.cluster.harness

import net.bestia.zone.cluster.link.NodeLink
import org.springframework.context.ConfigurableApplicationContext

/** One zone of a test cluster: a whole Spring context with its own world and tick. */
class ZoneNode(val nodeId: Int, context: ConfigurableApplicationContext) : AutoCloseable {

  private var running: ConfigurableApplicationContext? = context

  val context: ConfigurableApplicationContext
    get() {
      return checkNotNull(running) { "Zone node $nodeId is closed" }
    }

  val isRunning: Boolean
    get() {
      return running != null
    }

  val link: NodeLink
    get() {
      return bean()
    }

  inline fun <reified T : Any> bean(): T {
    return context.getBean(T::class.java)
  }

  /**
   * Lets go of the context too. JUnit keeps a finished test instance, and through it a closed node would hold
   * its whole world in memory until the suite ends.
   */
  override fun close() {
    running?.close()
    running = null
  }
}
