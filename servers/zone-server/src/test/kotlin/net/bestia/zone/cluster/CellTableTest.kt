package net.bestia.zone.cluster

import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import net.bestia.zone.cluster.CellOwnerStore.CellRow
import net.bestia.zone.config.ZoneConfig
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class CellTableTest {

  private val store = FakeCellOwnerStore()

  @Test
  fun `the first node of a database claims every cell`() {
    val mine = table(NODE).claimAtBoot(cellCount = 4)

    assertEquals(setOf(0, 1, 2, 3), mine)
  }

  @Test
  fun `a later node claims only what is free`() {
    table(NODE).claimAtBoot(cellCount = 2)

    val later = table(OTHER_NODE)
    val mine = later.claimAtBoot(cellCount = 4)

    assertEquals(setOf(2, 3), mine)
    assertEquals(NODE, later.ownerOf(0))
    assertEquals(setOf(NODE, OTHER_NODE), later.owners())
  }

  @Test
  fun `a node that does not simulate claims nothing and still knows the owners`() {
    table(NODE).claimAtBoot(cellCount = 2)

    val gateway = table(OTHER_NODE, ClusterConfig(simulatesWorld = false))
    val mine = gateway.claimAtBoot(cellCount = 2)

    assertEquals(emptySet(), mine)
    assertEquals(NODE, gateway.ownerOf(1))
  }

  @Test
  fun `a restarted node finds its cells again`() {
    table(NODE).claimAtBoot(cellCount = 3)

    val mine = table(NODE).claimAtBoot(cellCount = 3)

    assertEquals(setOf(0, 1, 2), mine)
  }

  @Test
  fun `a change of an owner is seen at the next refresh`() {
    val sut = table(NODE)
    sut.claimAtBoot(cellCount = 2)

    store.rows[1] = CellRow(cell = 1, nodeId = OTHER_NODE, epoch = 2, moveGroup = 1)
    sut.refresh()

    assertEquals(OTHER_NODE, sut.ownerOf(1))
    assertEquals(setOf(0), sut.cellsOf(NODE))
  }

  @Test
  fun `the table is read again only after it changed`() {
    val sut = table(NODE)
    sut.claimAtBoot(cellCount = 2)

    sut.refresh()
    sut.refresh()

    assertEquals(1, store.reads)
  }

  @Test
  fun `a node without registration owns every cell and asks no table`() {
    val alone = table(NODE, ClusterConfig(nodeRegistration = false))

    assertEquals(NODE, alone.ownerOf(17))
    assertEquals(setOf(NODE), alone.owners())
    assertEquals(0, store.reads)
  }

  @Test
  fun `an unclaimed cell has no owner`() {
    val sut = table(NODE)
    sut.claimAtBoot(cellCount = 2)

    assertNull(sut.ownerOf(9))
  }

  private fun table(nodeId: Int, config: ClusterConfig = ClusterConfig()): CellTable {
    val zone = ZoneConfig(bestiaBaseSlotCount = 1, bestiaMaxSlotCount = 1, jwtAuthSecretKey = "secret", shardId = nodeId)

    return CellTable(store, zone, config, SimpleMeterRegistry())
  }

  private class FakeCellOwnerStore : CellOwnerStore {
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

  private companion object {
    const val NODE = 3
    const val OTHER_NODE = 4
  }
}
