package net.bestia.zone.cluster.presence

import net.bestia.zone.session.PlayersElsewhere
import net.bestia.zone.util.AccountId
import org.springframework.stereotype.Component
import java.util.concurrent.ConcurrentHashMap

/** What the other nodes told about their players. Read from any thread. */
@Component
class PlayersOfOtherNodes(
  private val now: () -> Long = System::nanoTime,
) : PlayersElsewhere {

  private class Played(val nodeId: Int, val masterId: Long)

  private val played = ConcurrentHashMap<AccountId, Played>()
  private val heardAt = ConcurrentHashMap<Int, Long>()

  val isEmpty: Boolean
    get() {
      return played.isEmpty()
    }

  override fun nodeOf(accountId: AccountId): Int? {
    return played[accountId]?.nodeId
  }

  override fun masterOf(accountId: AccountId): Long? {
    return played[accountId]?.masterId
  }

  fun heard(fromNodeId: Int, news: PlayersNews) {
    heardAt[fromNodeId] = now()
    news.plays.forEach { (accountId, masterId) -> played[accountId] = Played(fromNodeId, masterId) }
    // An account that changed its node is told by both. Only the node it is known on may say that it is gone.
    news.gone.forEach { accountId -> removeIfOn(fromNodeId, accountId) }

    if (news.isAll) {
      played.keys.filter { it !in news.plays }.forEach { accountId -> removeIfOn(fromNodeId, accountId) }
    }
  }

  fun forgetNode(nodeId: Int) {
    heardAt.remove(nodeId)
    played.keys.toList().forEach { accountId -> removeIfOn(nodeId, accountId) }
  }

  /** A node that tells nothing any more may be gone, and its players with it. */
  fun dropTheSilent(silentNanos: Long) {
    val deadline = now() - silentNanos
    heardAt.filterValues { it < deadline }.keys.toList().forEach(::forgetNode)
  }

  private fun removeIfOn(nodeId: Int, accountId: AccountId) {
    played.computeIfPresent(accountId) { _, entry -> if (entry.nodeId == nodeId) null else entry }
  }
}
