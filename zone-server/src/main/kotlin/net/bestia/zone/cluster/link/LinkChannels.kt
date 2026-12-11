package net.bestia.zone.cluster.link

import io.netty.channel.Channel
import io.netty.util.AttributeKey
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicReferenceArray

/**
 * The connections of this node that finished their handshake, and the newest start seen of every peer. A
 * connection of an older start is closed as soon as a newer one shows up: the old process is gone or fenced.
 */
class LinkChannels {

  private val newestStart = ConcurrentHashMap<Int, Long>()
  private val outbound = ConcurrentHashMap<Int, AtomicReferenceArray<Channel?>>()
  private val all = ConcurrentHashMap.newKeySet<Channel>()

  /** @return false when [peer] is an older start than one already seen */
  fun know(peer: LinkPeer): Boolean {
    val newest = newestStart.merge(peer.nodeId, peer.incarnation, ::maxOf)!!
    if (newest > peer.incarnation) return false

    all.filter { val other = it.attr(PEER).get(); other.nodeId == peer.nodeId && other.incarnation < newest }
      .forEach { it.close() }
    return true
  }

  fun addInbound(peer: LinkPeer, channel: Channel) {
    track(peer, channel)
  }

  fun addOutbound(peer: LinkPeer, stream: LinkStream, channel: Channel) {
    val lanes = outbound.computeIfAbsent(peer.nodeId) { AtomicReferenceArray(LinkStream.entries.size) }

    lanes.getAndSet(stream.ordinal, channel)?.close()
    channel.closeFuture().addListener { lanes.compareAndSet(stream.ordinal, channel, null) }
    track(peer, channel)
  }

  private fun track(peer: LinkPeer, channel: Channel) {
    channel.attr(PEER).set(peer)
    all += channel
    channel.closeFuture().addListener { all -= channel }
  }

  fun outbound(nodeId: Int, stream: LinkStream): Channel? {
    return outbound[nodeId]?.get(stream.ordinal)
  }

  /** The peers this node can send to on at least one stream. */
  fun reachable(): Set<LinkPeer> {
    val peers = HashSet<LinkPeer>()
    for (lanes in outbound.values) {
      for (stream in LinkStream.entries) {
        lanes.get(stream.ordinal)?.let { peers += it.attr(PEER).get() }
      }
    }
    return peers
  }

  fun closeOutbound(nodeId: Int) {
    val lanes = outbound[nodeId] ?: return

    for (stream in LinkStream.entries) {
      lanes.get(stream.ordinal)?.close()
    }
  }

  fun closeAll() {
    all.forEach { it.close() }
  }

  private companion object {
    val PEER: AttributeKey<LinkPeer> = AttributeKey.valueOf("linkPeer")
  }
}
