package net.bestia.zone.cluster.link

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicReferenceArray

/**
 * The connections of this node that finished their handshake, and the newest start seen of every peer. A
 * connection of an older start is closed as soon as a newer one shows up: the old process is gone or fenced.
 */
class LinkChannels {

  private val newestStart = ConcurrentHashMap<Int, Long>()
  private val outbound = ConcurrentHashMap<Int, AtomicReferenceArray<LinkConnection?>>()
  private val all = ConcurrentHashMap.newKeySet<LinkConnection>()

  /** @return false when [peer] is an older start than one already seen */
  fun know(peer: LinkPeer): Boolean {
    val newest = newestStart.merge(peer.nodeId, peer.incarnation, ::maxOf)!!
    if (newest > peer.incarnation) return false

    all.filter { it.peer.nodeId == peer.nodeId && it.peer.incarnation < newest }
      .forEach { it.close("node ${peer.nodeId} started again") }
    return true
  }

  fun addInbound(connection: LinkConnection) {
    track(connection)
  }

  fun addOutbound(connection: LinkConnection) {
    val lanes = outbound.computeIfAbsent(connection.peer.nodeId) { AtomicReferenceArray(LinkStream.entries.size) }
    val lane = connection.stream.ordinal
    lanes.getAndSet(lane, connection)?.close("replaced by a newer connection")
    connection.whenClosed { lanes.compareAndSet(lane, connection, null) }
    track(connection)
  }

  private fun track(connection: LinkConnection) {
    all += connection
    connection.whenClosed { all -= connection }
  }

  fun outbound(nodeId: Int, stream: LinkStream): LinkConnection? {
    return outbound[nodeId]?.get(stream.ordinal)
  }

  /** The peers this node can send to on at least one stream. */
  fun reachable(): Set<LinkPeer> {
    val peers = HashSet<LinkPeer>()
    for (lanes in outbound.values) {
      for (stream in LinkStream.entries) {
        lanes.get(stream.ordinal)?.let { peers += it.peer }
      }
    }

    return peers
  }

  fun closeOutbound(nodeId: Int, reason: String) {
    val lanes = outbound[nodeId] ?: return
    for (stream in LinkStream.entries) {
      lanes.get(stream.ordinal)?.close(reason)
    }
  }

  fun closeAll(reason: String) {
    all.forEach { it.close(reason) }
  }
}
