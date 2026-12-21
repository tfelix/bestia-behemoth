package net.bestia.zone.cluster.relay

import net.bestia.zone.cluster.presence.PlayersOfOtherNodes
import net.bestia.zone.cluster.link.LinkTopic
import net.bestia.zone.cluster.link.NodeLink
import net.bestia.zone.cluster.watch.RemoteWatchers
import net.bestia.zone.message.ClientSockets
import net.bestia.zone.message.ConnectionTerminator
import net.bestia.zone.message.OutMessageHandler
import net.bestia.zone.message.SMSG
import net.bestia.zone.message.SharedSMSG
import org.springframework.context.annotation.Primary
import org.springframework.stereotype.Component

/**
 * Sends to an account wherever its connection is: to this node's own sockets, over the link to the gateway
 * node that holds it, or to the node it plays on when it only looks into this node's chunks. Senders address
 * an account and never learn which.
 */
@Component
@Primary
class RoutingOutMessageHandler(
  private val local: ClientSockets,
  private val remote: RemoteSessions,
  private val link: NodeLink,
  private val watchers: RemoteWatchers,
  private val elsewhere: PlayersOfOtherNodes = PlayersOfOtherNodes(),
) : OutMessageHandler, ConnectionTerminator {

  override fun sendMessage(playerId: Long, outMessage: SMSG) {
    val way = wayTo(playerId)
    if (way == null) {
      local.sendMessage(playerId, outMessage)
      return
    }

    relay(way, longArrayOf(playerId), listOf(encoded(outMessage)), skipBusy = false)
  }

  override fun sendMessages(playerId: Long, outMessages: Collection<SMSG>) {
    val way = wayTo(playerId)
    if (way == null) {
      local.sendMessages(playerId, outMessages)
      return
    }
    if (outMessages.isEmpty()) return

    relay(way, longArrayOf(playerId), outMessages.map(::encoded), skipBusy = false)
  }

  override fun shared(message: SMSG): SMSG {
    return local.shared(message)
  }

  override fun broadcast(playerIds: Collection<Long>, outMessage: SMSG) {
    if (allAreHere) {
      local.broadcast(playerIds, outMessage)
      return
    }

    relayEncoded(playerIds, outMessage, skipBusy = false) { here -> local.broadcast(here, outMessage) }
  }

  /**
   * Encodes [outMessage] once for all remote accounts and sends it once per node and way.
   *
   * @param toLocal takes the accounts that are not remote
   * @return how many remote accounts it was sent for
   */
  fun relayEncoded(playerIds: Collection<Long>, outMessage: SMSG, skipBusy: Boolean, toLocal: (List<Long>) -> Unit): Int {
    val here = ArrayList<Long>()
    val byWay = HashMap<Way, MutableList<Long>>()
    for (playerId in playerIds) {
      val way = wayTo(playerId)
      if (way == null) here += playerId else byWay.getOrPut(way) { ArrayList() } += playerId
    }

    if (here.isNotEmpty()) toLocal(here)
    if (byWay.isEmpty()) return 0

    val envelope = listOf(encoded(outMessage))
    var relayed = 0
    for ((way, accountIds) in byWay) {
      if (relay(way, accountIds.toLongArray(), envelope, skipBusy)) relayed += accountIds.size
    }
    return relayed
  }

  /**
   * Passes on what another node encoded for accounts that play here: to their sockets, or to their gateways.
   * An account that does not play here any more gets nothing.
   */
  fun passOn(message: RelayMessage.ToClients) {
    val here = ArrayList<Long>()
    val byGateway = HashMap<Int, MutableList<Long>>()
    for (accountId in message.accountIds) {
      val gateway = remote.gatewayOf(accountId)
      if (gateway == null) here += accountId else byGateway.getOrPut(gateway.nodeId) { ArrayList() } += accountId
    }

    if (here.isNotEmpty()) message.envelopes.forEach { local.writeEncoded(here, it, message.skipBusy) }
    for ((gateway, accountIds) in byGateway) {
      relay(Way(gateway, LinkTopic.CLIENT_OUT), accountIds.toLongArray(), message.envelopes, message.skipBusy)
    }
  }

  /** Sends what another node encoded to accounts this node addresses: on its sockets, at its gateways, or looking in. */
  fun sendEncoded(playerIds: Collection<Long>, envelope: ByteArray) {
    val here = ArrayList<Long>()
    val byWay = HashMap<Way, MutableList<Long>>()
    for (playerId in playerIds) {
      val way = wayTo(playerId)
      if (way == null) here += playerId else byWay.getOrPut(way) { ArrayList() } += playerId
    }

    if (here.isNotEmpty()) local.writeEncoded(here, envelope, skipBusy = false)
    for ((way, accountIds) in byWay) {
      relay(way, accountIds.toLongArray(), listOf(envelope), skipBusy = false)
    }
  }

  /** Whether a message for [playerId] leaves over the link. */
  fun isRemote(playerId: Long): Boolean {
    return wayTo(playerId) != null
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
    if (remote.isEmpty) return null

    return remote.gatewayOf(playerId)?.nodeId
  }

  /** A node that is alone has no remote players, no watchers and knows no players elsewhere: it pays three field reads per send. */
  private val allAreHere: Boolean
    get() {
      return remote.isEmpty && watchers.isEmpty && elsewhere.isEmpty
    }

  /** @return null for an account on this node's own sockets, and for one nobody knows */
  private fun wayTo(playerId: Long): Way? {
    if (allAreHere) return null

    remote.gatewayOf(playerId)?.let { return Way(it.nodeId, LinkTopic.CLIENT_OUT) }
    // The watchers first: they know of a change of node before the list of players does.
    val playsOn = watchers.nodeOf(playerId) ?: elsewhere.nodeOf(playerId) ?: return null

    // An account that came to play here still has its way back for a moment. Its socket wins.
    return if (local.isConnected(playerId)) null else Way(playsOn, LinkTopic.CHUNK_VIEW_OUT)
  }

  private fun relay(way: Way, accountIds: LongArray, envelopes: List<ByteArray>, skipBusy: Boolean): Boolean {
    return link.send(way.nodeId, way.topic, RelayCodec.encode(RelayMessage.ToClients(accountIds, envelopes, skipBusy)))
  }

  /** Where a message leaves this node to: a gateway as [LinkTopic.CLIENT_OUT], a viewer's node as [LinkTopic.CHUNK_VIEW_OUT]. */
  private data class Way(val nodeId: Int, val topic: LinkTopic)

  private fun encoded(message: SMSG): ByteArray {
    return if (message is SharedSMSG) message.encoded else message.toBnetEnvelope().toByteArray()
  }
}
