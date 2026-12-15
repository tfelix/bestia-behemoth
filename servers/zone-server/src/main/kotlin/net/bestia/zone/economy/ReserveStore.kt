package net.bestia.zone.economy

import net.bestia.zone.economy.persistence.WorldTreasury

/** The stored world reserve. A seam so the reserve's bookkeeping can be tested without a database. */
interface ReserveStore {

  /** The two sums of the row that every node adds to. */
  data class Totals(val reserve: Double, val goldReleased: Double)

  fun find(): WorldTreasury?

  fun deleteAll()

  /** Replaces the row. Only for a reserve that starts again from its opening balance. */
  fun overwrite(row: WorldTreasury)

  /**
   * Adds to the stored sums and returns them as they are afterwards, with what other nodes added.
   *
   * @param balancedThroughDay written when not null
   */
  fun add(reserve: Double, goldReleased: Double, balancedThroughDay: Double?): Totals
}
