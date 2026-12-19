package net.bestia.zone.cluster.persistence

import net.bestia.zone.cluster.CellOwnerStore
import net.bestia.zone.cluster.CellOwnerStore.CellRow
import org.springframework.stereotype.Component
import org.springframework.transaction.support.TransactionTemplate

@Component
class JpaCellOwnerStore(
  private val repository: ClusterCellRepository,
  private val transaction: TransactionTemplate,
) : CellOwnerStore {

  override fun all(): List<CellRow> {
    return transaction.execute {
      repository.findAll().map { CellRow(it.cell, it.nodeId, it.epoch, it.moveGroup) }
    } ?: emptyList()
  }

  override fun changeStamp(): Long {
    return transaction.execute { repository.epochSum() } ?: 0
  }

  /** Two nodes that claim in the same moment collide on the primary key, and the later one fails as a whole. */
  override fun claimUnowned(cellCount: Int, nodeId: Int): Int {
    return transaction.execute {
      val owned = repository.cells().toHashSet()
      val free = (0 until cellCount).filter { it !in owned }
      repository.saveAllAndFlush(free.map { ClusterCell(it, nodeId, FIRST_EPOCH, moveGroup = it) })

      free.size
    } ?: 0
  }

  override fun give(cells: Set<Int>, from: Int, to: Int): Int {
    return transaction.execute { repository.give(cells, from, to) } ?: 0
  }

  override fun regroup(groupByCell: IntArray): Int {
    return transaction.execute {
      val misgrouped = repository.findAll().filter { it.cell < groupByCell.size && it.moveGroup != groupByCell[it.cell] }
      misgrouped.sumOf { repository.setMoveGroup(it.cell, groupByCell[it.cell]) }
    } ?: 0
  }

  private companion object {
    const val FIRST_EPOCH = 1L
  }
}
