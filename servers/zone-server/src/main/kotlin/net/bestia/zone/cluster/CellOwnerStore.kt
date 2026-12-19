package net.bestia.zone.cluster

/** The rows that say which node simulates which cell. A port, so the table is tested without a database. */
interface CellOwnerStore {

  fun all(): List<CellRow>

  /** Grows with every new row and every change of an owner, so a reader sees cheaply that nothing changed. */
  fun changeStamp(): Long

  /**
   * Gives every cell below [cellCount] that has no row to [nodeId].
   *
   * @return how many cells that were
   */
  fun claimUnowned(cellCount: Int, nodeId: Int): Int

  /**
   * Makes [to] the owner of those of [cells] that [from] owns, and raises their epoch.
   *
   * @return how many cells changed their owner
   */
  fun give(cells: Set<Int>, from: Int, to: Int): Int

  /**
   * Writes the move group of every cell that has a row.
   *
   * @param groupByCell the group of each cell, at the cell's number
   * @return how many rows changed
   */
  fun regroup(groupByCell: IntArray): Int

  /**
   * @property epoch counts the owners the cell had. A write that names an older epoch comes from a node that
   *   gave the cell away.
   * @property moveGroup the lowest cell of the cells that change their owner only together with this one
   */
  data class CellRow(val cell: Int, val nodeId: Int, val epoch: Long, val moveGroup: Int)
}
