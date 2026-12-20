package net.bestia.zone.cluster

import io.github.oshai.kotlinlogging.KotlinLogging
import org.springframework.boot.SpringApplication
import org.springframework.context.ConfigurableApplicationContext
import org.springframework.stereotype.Component
import kotlin.system.exitProcess

/**
 * Ends the process of a node that lost its id. It holds sockets and memory of a world another process now
 * runs, so nothing it could still do is wanted. Whatever runs the node starts it again.
 */
@Component
class LostNodeExit(
  fence: NodeFence,
  private val context: ConfigurableApplicationContext,
  private val config: ClusterConfig,
) {

  init {
    fence.onLost(::exit)
  }

  /** For a node whose memory fell behind the other nodes with no way to catch up. Its next start reads the rows. */
  fun startAnew(why: String) {
    LOG.error { why }
    exit()
  }

  private fun exit() {
    if (!config.exitWhenLost) {
      return
    }

    // Not on the heartbeat thread: closing the context waits for that thread to stop.
    Thread({
      LOG.error { "Stopping this process" }
      exitProcess(SpringApplication.exit(context, { EXIT_CODE }))
    }, "zone-lost-node-exit").start()
  }

  private companion object {
    private val LOG = KotlinLogging.logger { }
    const val EXIT_CODE = 3
  }
}
