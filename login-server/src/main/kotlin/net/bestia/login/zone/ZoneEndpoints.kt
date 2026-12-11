package net.bestia.login.zone

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.bus.NodeBoard
import net.bestia.bus.NodeNotice
import org.springframework.stereotype.Service

/**
 * Picks the zone node a client should connect to: the one the account last played on, else the emptiest one
 * that simulates the world. A client connected there needs no second node to pass its messages on.
 */
@Service
class ZoneEndpoints(private val board: NodeBoard) {

  /** @return `host:port`, or null when nothing is known; the client then uses the address it was built with */
  fun forAccount(accountId: Long): String? {
    return try {
      val notices = board.notices()
      val home = board.homeOf(accountId)

      (notices.firstOrNull { it.nodeId == home } ?: emptiest(notices))?.publicEndpoint
    } catch (e: Exception) {
      // The board is a hint. A login must not fail because Valkey is away.
      LOG.warn { "No zone endpoint for account $accountId: ${e.message}" }
      null
    }
  }

  private fun emptiest(notices: List<NodeNotice>): NodeNotice? {
    val simulating = notices.filter { it.simulatesWorld }

    return simulating.ifEmpty { notices }.minWithOrNull(compareBy({ it.players }, { it.nodeId }))
  }

  private companion object {
    private val LOG = KotlinLogging.logger { }
  }
}
