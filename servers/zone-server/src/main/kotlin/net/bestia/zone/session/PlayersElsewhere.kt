package net.bestia.zone.session

import net.bestia.zone.util.AccountId

/** Who plays on the other nodes of a cluster, as far as this node has heard. A moment old, never a lock. */
interface PlayersElsewhere {

  /** The node [accountId] plays a master on, or null when it plays on this node or nowhere. */
  fun nodeOf(accountId: AccountId): Int?

  /** The master [accountId] plays on another node. */
  fun masterOf(accountId: AccountId): Long?

  companion object {
    /** A node that is alone. */
    val NONE = object : PlayersElsewhere {
      override fun nodeOf(accountId: AccountId): Int? {
        return null
      }

      override fun masterOf(accountId: AccountId): Long? {
        return null
      }
    }
  }
}
