package net.bestia.zone.cluster.relay

import net.bestia.zone.cluster.link.LinkTopic
import net.bestia.zone.cluster.link.NodeLink
import net.bestia.zone.message.ClientSockets
import net.bestia.zone.message.ConnectionTerminator
import net.bestia.zone.message.OutMessageHandler
import net.bestia.zone.message.SMSG
import org.springframework.context.annotation.Primary
import org.springframework.stereotype.Component

/**
 * Sends to an account wherever its connection is: to this node's own sockets, or over the link to the gateway
 * node that holds it. Senders address an account and never learn which.
 */
@Component
@Primary
class RoutingOutMessageHandler(
  private val local: ClientSockets,
  private val remote: RemoteSessions,
  private val link: NodeLink,
) : OutMessageHandler, ConnectionTerminator {

  override fun sendMessage(playerId: Long, outMessage: SMSG) {
    val gateway = gatewayOf(playerId)
    if (gateway == null) {
      local.sendMessage(playerId, outMessage)
      return
    }

    relay(gateway, longArrayOf(playerId), listOf(encoded(outMessage)), skipBusy = false)
  }

  override fun sendMessages(playerId: Long, outMessages: Collection<SMSG>) {
    val gateway = gatewayOf(playerId)
    if (gateway == null) {
      local.sendMessages(playerId, outMessages)
      return
    }
    if (outMessages.isEmpty()) return

    relay(gateway, longArrayOf(playerId), outMessages.map(::encoded), skipBusy = false)
  }

  override fun broadcast(playerIds: Collection<Long>, outMessage: SMSG) {
    if (remote.isEmpty) {
      local.broadcast(playerIds, outMessage)
      return
    }

    relayEncoded(playerIds, outMessage, skipBusy = false) { here -> local.broadcast(here, outMessage) }
  }

  /**
   * Encodes [outMessage] once for all remote accounts and sends it once per gateway node.
   *
   * @param toLocal takes the accounts that are not remote
   * @return how many remote accounts it was sent for
   */
  fun relayEncoded(playerIds: Collection<Long>, outMessage: SMSG, skipBusy: Boolean, toLocal: (List<Long>) -> Unit): Int {
    val here = ArrayList<Long>()
    val byGateway = HashMap<Int, MutableList<Long>>()
    for (playerId in playerIds) {
      val gateway = remote.gatewayOf(playerId)
      if (gateway == null) here += playerId else byGateway.getOrPut(gateway.nodeId) { ArrayList() } += playerId
    }

    if (here.isNotEmpty()) toLocal(here)
    if (byGateway.isEmpty()) return 0

    val envelope = listOf(encoded(outMessage))
    var relayed = 0
    for ((gateway, accountIds) in byGateway) {
      if (relay(gateway, accountIds.toLongArray(), envelope, skipBusy)) relayed += accountIds.size
    }
    return relayed
  }

  fun isRemote(playerId: Long): Boolean {
    return gatewayOf(playerId) != null
  }

  override val connectedAccountIds: Set<Long>
    get() {
      return if (remote.isEmpty) local.connectedAccountIds else local.connectedAccountIds + remote.accountIds()
    }

  override fun isConnected(playerId: Long): Boolean {
    return gatewayOf(playerId) != null || local.isConnected(playerId)
  }

  override fun disconnect(accountId: Long, reason: String): Boolean {
    val gateway = gatewayOf(accountId) ?: return local.disconnect(accountId, reason)

    return link.send(gateway, LinkTopic.CLIENT_CLOSE, RelayCodec.encode(RelayMessage.Close(accountId, reason)))
  }

  private fun gatewayOf(playerId: Long): Int? {
    // A node without remote players, which is every single node, pays one field read per send.
    if (remote.isEmpty) return null

    return remote.gatewayOf(playerId)?.nodeId
  }

  private fun relay(gateway: Int, accountIds: LongArray, envelopes: List<ByteArray>, skipBusy: Boolean): Boolean {
    return link.send(gateway, LinkTopic.CLIENT_OUT, RelayCodec.encode(RelayMessage.ToClients(accountIds, envelopes, skipBusy)))
  }

  private fun encoded(message: SMSG): ByteArray {
    return message.toBnetEnvelope().toByteArray()
  }
}
