package net.bestia.zone.item.container

import net.bestia.zone.item.ItemProvenance
import net.bestia.zone.item.persistence.ItemRepository
import net.bestia.zone.item.persistence.findByIdentifierOrThrow
import net.bestia.zone.scenarios.ScenarioDataSetup
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.context.ActiveProfiles
import org.springframework.transaction.support.TransactionTemplate

/** Every way an item reaches or leaves a master leaves a row that says who moved it. */
@SpringBootTest
@ActiveProfiles("no-socket", "test")
class InventoryServiceLogTest {

  @Autowired
  private lateinit var inventoryService: InventoryService

  @Autowired
  private lateinit var itemRepository: ItemRepository

  @Autowired
  private lateinit var testFixture: ScenarioDataSetup.TestFixture

  @Autowired
  private lateinit var jdbc: JdbcTemplate

  @Autowired
  private lateinit var transactions: TransactionTemplate

  private val giver: Long get() = testFixture.itemTestMasterIds[0]
  private val receiver: Long get() = testFixture.itemTestMasterIds[1]

  private fun rowsAfter(id: Long, masterId: Long): List<Map<String, Any?>> {
    return jdbc.queryForList("SELECT * FROM game_event WHERE id > ? AND master_id = ? AND kind = 'ITEM' ORDER BY id", id, masterId)
  }

  private fun newestRow(): Long {
    return jdbc.queryForObject("SELECT COALESCE(MAX(id), 0) FROM game_event", Long::class.java)!!
  }

  @Test
  fun `a trade is a row on each side that names the other`() {
    val apple = itemRepository.findByIdentifierOrThrow("apple").id
    inventoryService.addItem(giver, "apple", 4)
    val offered = inventoryService.reserveForTrade(giver, TRADE, apple, 0L, 4)!!
    val before = newestRow()

    inventoryService.settleTrade(TRADE, giver, receiver, setOf(offered.offerSlotId), emptySet())

    val lost = rowsAfter(before, giver).single()
    val gained = rowsAfter(before, receiver).single()
    assertEquals(listOf(-4L, receiver, apple), listOf(lost["amount"], lost["other_master_id"], lost["item_id"]))
    assertEquals(listOf(4L, giver, apple), listOf(gained["amount"], gained["other_master_id"], gained["item_id"]))
  }

  @Test
  fun `a rolled back grant leaves no row`() {
    val before = newestRow()

    transactions.executeWithoutResult { status ->
      inventoryService.addItem(giver, "apple", 1)
      status.setRollbackOnly()
    }

    assertEquals(emptyList<Any>(), rowsAfter(before, giver))
  }

  @Test
  fun `a copy is logged with its own id`() {
    val sword = itemRepository.findAll().first { !it.stackable }
    val before = newestRow()

    val instance = inventoryService.mintInstanceForMaster(giver, sword)
    inventoryService.destroyInstance(giver, instance.id)

    assertEquals(listOf(1L to instance.id, -1L to instance.id), rowsAfter(before, giver).map { it["amount"] to it["item_instance_id"] })
  }

  @Test
  fun `the row says which code moved the item`() {
    val apple = itemRepository.findByIdentifierOrThrow("apple").id
    val signed = ItemProvenance("Wieland", "Genesis")
    val before = newestRow()

    net.bestia.zone.gamelog.OutsideCaller(inventoryService).give(giver, apple, signed)

    val row = rowsAfter(before, giver).single()
    // The bag is shared with other tests, which expect one pile of apples.
    inventoryService.removeNamedFromOwner(giver, null, apple, 1, uniqueId = 0L, provenance = signed)
    assertEquals(listOf("gamelog", "OutsideCaller.give"), listOf(row["cause"], row["detail"]))
  }

  private companion object {
    const val TRADE = 910_001L
  }
}
