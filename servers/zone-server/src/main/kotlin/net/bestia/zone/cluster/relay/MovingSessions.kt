package net.bestia.zone.cluster.relay

import net.bestia.zone.cluster.link.LinkTopic
import net.bestia.zone.cluster.link.NodeLink
import org.springframework.stereotype.Component
import java.util.concurrent.ConcurrentHashMap

/**
 * What clients send while their session changes its node. The old node keeps it until the new node has the
 * session and sends it after, so a border costs a client no message.
 */
@Component
class MovingSessions(private val link: NodeLink) {

  private class Kept {
    val envelopes = ArrayList<ByteArray>()
    var goneTo: Int? = null
    var isBack = false
  }

  private class Move(val nodeId: Int, val atNanos: Long = System.nanoTime()) {
    val isFresh: Boolean
      get() {
        return System.nanoTime() - atNanos < FORWARDED_NANOS
      }
  }

  private val kept = ConcurrentHashMap<Long, Kept>()
  private val goneTo = ConcurrentHashMap<Long, Move>()
  private val cameFrom = ConcurrentHashMap<Long, Move>()

  /** Cheap, for the way every client message takes: false on a node no session ever left. */
  fun isOnTheMove(accountId: Long): Boolean {
    return kept.containsKey(accountId) || goneTo.containsKey(accountId)
  }

  fun leaves(accountId: Long) {
    cameFrom.remove(accountId)
    goneTo.remove(accountId)
    kept[accountId] = Kept()
  }

  /** @return false when the session is here, so the message is for this node */
  fun take(accountId: Long, envelope: ByteArray): Boolean {
    val waiting = kept[accountId]
    if (waiting != null) {
      synchronized(waiting) {
        if (waiting.isBack) return false

        val to = waiting.goneTo
        if (to != null) forward(to, accountId, envelope) else if (waiting.envelopes.size < MAX_KEPT) waiting.envelopes += envelope
        return true
      }
    }

    // A gateway that was not told yet still sends here for a moment.
    val gone = goneTo[accountId] ?: return false
    if (!gone.isFresh) {
      goneTo.remove(accountId, gone)
      return false
    }
    forward(gone.nodeId, accountId, envelope)

    return true
  }

  fun arrivedOn(accountId: Long, nodeId: Int) {
    goneTo.values.removeIf { !it.isFresh }
    goneTo[accountId] = Move(nodeId)
    val waiting = kept.remove(accountId) ?: return
    synchronized(waiting) {
      waiting.goneTo = nodeId
      waiting.envelopes.forEach { forward(nodeId, accountId, it) }
      waiting.envelopes.clear()
    }
  }

  /** @return what the client sent meanwhile, for this node after all */
  fun cameBack(accountId: Long): List<ByteArray> {
    val waiting = kept.remove(accountId) ?: return emptyList()
    synchronized(waiting) {
      waiting.isBack = true
      return waiting.envelopes.toList()
    }
  }

  /** The new node's side: [nodeId] may send after what it kept. */
  fun arrivesFrom(accountId: Long, nodeId: Int) {
    kept.remove(accountId)
    goneTo.remove(accountId)
    cameFrom.values.removeIf { !it.isFresh }
    cameFrom[accountId] = Move(nodeId)
  }

  fun cameFrom(accountId: Long, nodeId: Int): Boolean {
    val from = cameFrom[accountId] ?: return false

    return from.nodeId == nodeId && from.isFresh
  }

  private fun forward(to: Int, accountId: Long, envelope: ByteArray) {
    link.send(to, LinkTopic.CLIENT_IN, RelayCodec.encode(RelayMessage.FromClient(accountId, envelope)))
  }

  private companion object {
    /** A client that sends more than this in the moment of a change is not one to keep in step. */
    const val MAX_KEPT = 256

    /** How long a gateway may take to learn of the new node. */
    const val FORWARDED_NANOS = 10_000_000_000L
  }
}
