package net.bestia.zone.cluster.watch

import net.bestia.zone.cluster.OwnedCells
import net.bestia.zone.world.stream.ChunkSubscriptionService
import net.bestia.zone.world.stream.OwedChunks
import org.springframework.stereotype.Component
import java.util.concurrent.ConcurrentHashMap

/**
 * The owner's side: accounts that play on another node and hold chunks of this one. Each is sent the chunk and
 * is then a subscriber of it like a player of this node, so it is sent the entities, props and edits in it.
 *
 * Changed on the tick only. [nodeOf] is read by whoever sends.
 */
@Component
class RemoteWatchers(
  private val subscriptions: ChunkSubscriptionService,
  private val owned: OwnedCells,
  private val owed: OwedChunks,
  private val now: () -> Long = System::nanoTime,
) {

  private val nodeByAccount = ConcurrentHashMap<Long, Int>()

  /** Accounts that hold no chunk here any more, with the time they let the last one go. */
  private val idleSince = HashMap<Long, Long>()

  val isEmpty: Boolean
    get() {
      return nodeByAccount.isEmpty()
    }

  /** @return the node [accountId] plays on, when it holds or just held chunks of this node */
  fun nodeOf(accountId: Long): Int? {
    return nodeByAccount[accountId]
  }

  /**
   * [accountId] came to play on this node. It keeps the chunks it held here, as a player of this node, and what
   * its old node still says about them is not for this node any more.
   */
  fun playsHereNow(accountId: Long) {
    nodeByAccount.remove(accountId)
    idleSince.remove(accountId)
  }

  fun apply(fromNode: Int, watch: ChunkWatch) {
    forgetTheIdle()
    if (watch.holds) hold(fromNode, watch) else letGo(watch)
  }

  private fun hold(fromNode: Int, watch: ChunkWatch) {
    // Sent before the chunk's cell left this node: its new owner hears of the account by itself.
    if (!owned.ownsColumn(watch.chunk.x, watch.chunk.y)) return
    nodeByAccount[watch.accountId] = fromNode
    idleSince.remove(watch.accountId)
    owed.owe(watch.accountId, watch.chunk)
  }

  private fun letGo(watch: ChunkWatch) {
    if (!nodeByAccount.containsKey(watch.accountId)) return

    owed.cancel(watch.accountId, watch.chunk)
    subscriptions.unsend(watch.accountId, watch.chunk)
    val holdsNothing = subscriptions.sentTo(watch.accountId).isEmpty() && !owed.isOwedTo(watch.accountId)
    if (holdsNothing) idleSince[watch.accountId] = now()
  }

  /**
   * The players of [nodeId] let go of every chunk, and are told what vanishes with it: their node tells next
   * what they hold. For a node whose picture of this one may be wrong, because a message between them was lost.
   */
  fun startOver(nodeId: Int) {
    val accounts = nodeByAccount.filterValues { it == nodeId }.keys
    for (accountId in accounts) {
      owed.forget(accountId)
      subscriptions.sentTo(accountId).toList().forEach { subscriptions.unsend(accountId, it) }
      idleSince[accountId] = now()
    }
  }

  /** The players of a node that is gone see nothing any more. */
  fun forgetNode(nodeId: Int) {
    val gone = nodeByAccount.filterValues { it == nodeId }.keys
    for (accountId in gone) {
      owed.forget(accountId)
      subscriptions.forget(accountId)
      nodeByAccount.remove(accountId)
      idleSince.remove(accountId)
    }
  }

  /**
   * An account keeps its way back for a moment after its last chunk: the entities of that chunk are told to
   * vanish at the end of the tick, and that message still has to find the account.
   */
  private fun forgetTheIdle() {
    if (idleSince.isEmpty()) return

    val deadline = now() - WAY_BACK_KEPT_NANOS
    val forgotten = idleSince.filterValues { it < deadline }.keys.toList()
    for (accountId in forgotten) {
      idleSince.remove(accountId)
      nodeByAccount.remove(accountId)
    }
  }

  private companion object {
    const val WAY_BACK_KEPT_NANOS = 5_000_000_000L
  }
}
