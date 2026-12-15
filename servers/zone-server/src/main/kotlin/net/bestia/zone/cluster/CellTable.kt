package net.bestia.zone.cluster

import io.github.oshai.kotlinlogging.KotlinLogging
import io.micrometer.core.instrument.MeterRegistry
import net.bestia.zone.config.ZoneConfig
import org.springframework.stereotype.Component

/**
 * Which node simulates which cell, as this node last read it from the database. Memory only, so the tick may
 * ask. A node that runs without registration shares its database with no other node and owns the cells alone.
 */
@Component
class CellTable(
  private val store: CellOwnerStore,
  private val zone: ZoneConfig,
  private val config: ClusterConfig,
  meters: MeterRegistry,
) {

  @Volatile
  private var ownerByCell: Map<Int, Int> = emptyMap()

  private var readStamp = NOTHING_READ

  init {
    meters.gauge("zone.cells.owned", this) { it.cellsOf(zone.shardId).size.toDouble() }
  }

  /** @return null for a cell that no node has claimed */
  fun ownerOf(cell: Int): Int? {
    if (!config.nodeRegistration) {
      return zone.shardId.takeIf { config.simulatesWorld }
    }

    return ownerByCell[cell]
  }

  /** Every node that simulates some ground. */
  fun owners(): Set<Int> {
    if (!config.nodeRegistration) {
      return if (config.simulatesWorld) setOf(zone.shardId) else emptySet()
    }

    return ownerByCell.values.toSet()
  }

  fun cellsOf(nodeId: Int): Set<Int> {
    return ownerByCell.filterValues { it == nodeId }.keys
  }

  /**
   * At boot, under the boot lock. A node that simulates takes the cells nobody has: all of them on a new
   * database, none when the other nodes hold them.
   *
   * @return the cells of this node
   */
  fun claimAtBoot(cellCount: Int): Set<Int> {
    if (config.simulatesWorld) {
      val claimed = store.claimUnowned(cellCount, zone.shardId)
      if (claimed > 0) LOG.info { "Zone node ${zone.shardId} claimed $claimed of $cellCount cells" }
    }
    refresh()

    return cellsOf(zone.shardId)
  }

  /** Off the tick: this asks the database. */
  @Synchronized
  fun refresh() {
    val stamp = store.changeStamp()
    if (stamp == readStamp) return

    val before = ownerByCell
    val now = store.all().associate { it.cell to it.nodeId }
    ownerByCell = now
    readStamp = stamp
    warnOfCellsTaken(before, now)
  }

  /** Cells change their owner by a handover that this node takes part in, never under it. */
  private fun warnOfCellsTaken(before: Map<Int, Int>, now: Map<Int, Int>) {
    val taken = before.filter { (cell, owner) -> owner == zone.shardId && now[cell] != owner }.keys
    if (taken.isNotEmpty()) {
      LOG.error { "Cells $taken of zone node ${zone.shardId} now belong to another node, and no handover took place" }
    }
  }

  private companion object {
    private val LOG = KotlinLogging.logger { }

    const val NOTHING_READ = -1L
  }
}
