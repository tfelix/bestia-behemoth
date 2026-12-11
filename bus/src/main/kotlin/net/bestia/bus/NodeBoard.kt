package net.bestia.bus

/**
 * Where the login server learns which zone node a client should connect to. A hint only: a notice lapses when
 * its node stops renewing it, and a client that gets no hint or a stale one still reaches the game.
 */
interface NodeBoard {

  fun post(notice: NodeNotice, ttlSeconds: Long)

  /** Remembers the node [accountIds] play on, so their next connection goes straight to it. */
  fun rememberHome(accountIds: Collection<Long>, nodeId: String, ttlSeconds: Long)

  /** The notices that have not lapsed. */
  fun notices(): List<NodeNotice>

  fun homeOf(accountId: Long): String?
}
