package net.bestia.zone.cluster.persistence

import net.bestia.zone.cluster.CellOwnerStore.CellRow
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.test.context.ActiveProfiles
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@SpringBootTest
@ActiveProfiles("no-socket", "test")
class JpaCellOwnerStoreTest {

  @Autowired
  private lateinit var store: JpaCellOwnerStore

  @Autowired
  private lateinit var repository: ClusterCellRepository

  @BeforeEach
  fun emptyTable() {
    repository.deleteAllInBatch()
  }

  @Test
  fun `free cells go to the node that claims, taken ones stay`() {
    assertEquals(2, store.claimUnowned(cellCount = 2, nodeId = 5))
    assertEquals(1, store.claimUnowned(cellCount = 3, nodeId = 6))

    val rows = store.all().sortedBy { it.cell }
    assertEquals(
      listOf(CellRow(0, 5, epoch = 1, moveGroup = 0), CellRow(1, 5, epoch = 1, moveGroup = 1), CellRow(2, 6, epoch = 1, moveGroup = 2)),
      rows,
    )
  }

  @Test
  fun `the stamp grows with a new cell and with a new owner`() {
    store.claimUnowned(cellCount = 2, nodeId = 5)
    val afterClaim = store.changeStamp()

    store.claimUnowned(cellCount = 3, nodeId = 5)
    val afterGrowth = store.changeStamp()
    assertTrue(afterGrowth > afterClaim)

    val moved = repository.findById(1).get()
    moved.nodeId = 6
    moved.epoch += 1
    repository.saveAndFlush(moved)
    assertTrue(store.changeStamp() > afterGrowth)
  }

  @Test
  fun `only the cells whose group changed are written`() {
    store.claimUnowned(cellCount = 3, nodeId = 5)

    assertEquals(1, store.regroup(intArrayOf(0, 0, 2)))
    assertEquals(0, store.regroup(intArrayOf(0, 0, 2)))

    assertEquals(listOf(0, 0, 2), store.all().sortedBy { it.cell }.map { it.moveGroup })
  }
}
