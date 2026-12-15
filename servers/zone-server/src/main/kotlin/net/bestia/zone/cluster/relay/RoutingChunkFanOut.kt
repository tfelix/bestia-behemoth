package net.bestia.zone.cluster.relay

import net.bestia.zone.message.ChunkFanOut
import net.bestia.zone.message.SMSG
import org.springframework.context.annotation.Primary
import org.springframework.stereotype.Component

/** The fan-out for accounts on this node's sockets and on other nodes alike, still encoded once per message. */
@Component
@Primary
class RoutingChunkFanOut(
  /** Spring leaves this bean itself out of the list, so the one entry is the node's own fan-out. */
  locals: List<ChunkFanOut>,
  private val routing: RoutingOutMessageHandler,
) : ChunkFanOut {

  private val local = locals.single()

  override fun fanOut(accountIds: Collection<Long>, message: SMSG): Int {
    var written = 0
    written += routing.relayEncoded(accountIds, message, skipBusy = false) { here -> written += local.fanOut(here, message) }
    return written
  }

  /**
   * A remote account is written to even when busy: this node cannot see its connection, and a chunk skipped
   * on the gateway would never be sent again. The gateway's slow-consumer guard bounds what may queue there.
   */
  override fun sendToIfWritable(accountId: Long, message: SMSG): Boolean {
    if (!routing.isRemote(accountId)) return local.sendToIfWritable(accountId, message)

    return routing.relayEncoded(listOf(accountId), message, skipBusy = false) {} == 1
  }
}
