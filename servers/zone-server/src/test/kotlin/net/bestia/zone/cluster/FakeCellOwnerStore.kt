package net.bestia.zone.cluster

import net.bestia.zone.cluster.CellOwnerStore.CellRow

/** The cell table without a database. */
class FakeCellOwnerStore : CellOwnerStore {
  val rows = HashMap<Int, CellRow>()
  var reads = 0

  override fun all(): List<CellRow> {
    reads++
    return rows.values.toList()
  }

  override fun changeStamp(): Long {
    return rows.values.sumOf { it.epoch }
  }

  override fun claimUnowned(cellCount: Int, nodeId: Int): Int {
    val free = (0 until cellCount).filter { it !in rows }
    free.forEach { rows[it] = CellRow(it, nodeId, epoch = 1, moveGroup = it) }

    return free.size
  }

  override fun give(cells: Set<Int>, from: Int, to: Int): Int {
    val given = rows.values.filter { it.cell in cells && it.nodeId == from }
    given.forEach { rows[it.cell] = it.copy(nodeId = to, epoch = it.epoch + 1) }

    return given.size
  }

  override fun regroup(groupByCell: IntArray): Int {
    return 0
  }
}
