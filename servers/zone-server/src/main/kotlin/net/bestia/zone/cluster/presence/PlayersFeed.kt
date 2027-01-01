package net.bestia.zone.cluster.presence

import net.bestia.zone.cluster.link.LinkPeer
import net.bestia.zone.cluster.link.LinkReceiver
import net.bestia.zone.cluster.link.LinkStream
import net.bestia.zone.cluster.link.LinkTopic
import net.bestia.zone.cluster.link.LinkWatcher
import net.bestia.zone.cluster.link.NodeLink
import net.bestia.zone.config.SchedulingConfig
import net.bestia.zone.session.ConnectionInfoService
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

/**
 * Tells every other node which accounts play here, and keeps what they tell. Party, guild and chat ask "is this
 * player there" for players of any node, and a message for one of them needs the node to send it to.
 *
 * A change goes out within [ROUND_MILLIS]. The whole list goes out to a new peer and every [ALL_NANOS], which
 * repairs what a lost message left wrong.
 */
@Component
class PlayersFeed(
  private val sessions: ConnectionInfoService,
  private val link: NodeLink,
  private val others: PlayersOfOtherNodes,
  private val now: () -> Long = System::nanoTime,
) : LinkReceiver, LinkWatcher {

  private class Told(val plays: Map<Long, Long>, val allAtNanos: Long)

  /** Per start of a peer: one that started anew knows nothing. */
  private val told = HashMap<LinkPeer, Told>()

  override val topic = LinkTopic.PLAYERS

  @Scheduled(fixedDelay = ROUND_MILLIS, scheduler = SchedulingConfig.CLUSTER_CLOCKS)
  @Synchronized
  fun round() {
    val peers = link.connectedPeers()
    told.keys.retainAll(peers)
    if (peers.isEmpty()) return

    val plays = sessions.activeMasters()
    peers.forEach { tell(it, plays) }
    others.dropTheSilent(SILENT_NANOS)
  }

  private fun tell(peer: LinkPeer, plays: Map<Long, Long>) {
    val before = told[peer]
    val news = when {
      before == null || now() - before.allAtNanos >= ALL_NANOS -> PlayersNews(isAll = true, plays, gone = emptySet())
      else -> changesSince(before.plays, plays) ?: return
    }

    // Not remembered when the link did not take it: the next round tells the same again.
    if (!link.send(peer.nodeId, LinkTopic.PLAYERS, news.encode())) return

    told[peer] = Told(plays, if (news.isAll) now() else before!!.allAtNanos)
  }

  private fun changesSince(before: Map<Long, Long>, plays: Map<Long, Long>): PlayersNews? {
    val changed = plays.filter { (accountId, masterId) -> before[accountId] != masterId }
    val gone = before.keys - plays.keys
    if (changed.isEmpty() && gone.isEmpty()) return null

    return PlayersNews(isAll = false, changed, gone)
  }

  override fun receive(from: LinkPeer, payload: ByteArray) {
    others.heard(from.nodeId, PlayersNews.decode(payload))
  }

  @Synchronized
  override fun peerLost(nodeId: Int, stream: LinkStream) {
    if (stream != LinkStream.REPLICATION) return

    told.keys.removeIf { it.nodeId == nodeId }
    others.forgetNode(nodeId)
  }

  companion object {
    const val ROUND_MILLIS = 200L
    const val ALL_NANOS = 5_000_000_000L

    /** Three whole lists missed. */
    const val SILENT_NANOS = 3 * ALL_NANOS
  }
}
