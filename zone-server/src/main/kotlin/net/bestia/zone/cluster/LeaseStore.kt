package net.bestia.zone.cluster

import java.time.Duration

/** The rows that say which node holds which lease. A port, so the keeping rules are tested without a database. */
interface LeaseStore {

  /**
   * Holds [name] for [length] from now if this start of the node may have it.
   *
   * @return the lease's epoch, or null while another node holds it
   */
  fun renewOrTake(name: String, nodeId: Int, incarnation: Long, length: Duration): Long?

  /** Ends the lease now, so another node need not wait for it to run out. */
  fun giveUp(name: String, nodeId: Int, incarnation: Long)
}
