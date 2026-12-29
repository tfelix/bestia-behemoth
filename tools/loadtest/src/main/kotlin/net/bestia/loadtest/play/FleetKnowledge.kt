package net.bestia.loadtest.play

import java.util.concurrent.ConcurrentHashMap

/** What the bots of one run tell each other: who keeps a shop, and which creature is already being fought. */
class FleetKnowledge {

  private val merchants = ConcurrentHashMap.newKeySet<Long>()
  private val others = ConcurrentHashMap.newKeySet<Long>()
  private val prey = ConcurrentHashMap.newKeySet<Long>()

  fun remember(townspersonId: Long, isMerchant: Boolean) {
    (if (isMerchant) merchants else others).add(townspersonId)
  }

  fun isMerchant(id: Long): Boolean {
    return id in merchants
  }

  fun isUnknown(id: Long): Boolean {
    return id !in merchants && id !in others
  }

  /** @return false when another bot fights it already */
  fun claimPrey(id: Long): Boolean {
    return prey.add(id)
  }

  fun releasePrey(id: Long) {
    prey.remove(id)
  }
}
