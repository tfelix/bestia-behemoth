package net.bestia.zone.item.container

import net.bestia.zone.item.ItemNotFoundException
import net.bestia.zone.item.persistence.ItemRepository
import net.bestia.zone.item.persistence.findByIdentifierOrThrow
import net.bestia.zone.scenarios.ScenarioDataSetup
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.test.context.ActiveProfiles

@SpringBootTest
@ActiveProfiles("no-socket", "test")
class InventoryServiceExchangeTest {

  @Autowired
  private lateinit var inventoryService: InventoryService

  @Autowired
  private lateinit var itemRepository: ItemRepository

  @Autowired
  private lateinit var testFixture: ScenarioDataSetup.TestFixture

  private val trader: Long get() = testFixture.itemTestMasterIds[0]
  private val apple: Long get() = itemRepository.findByIdentifierOrThrow("apple").id
  private val sword get() = itemRepository.findAll().first { !it.stackable && it.maxDurability > 0 }

  @Test
  fun `what is given leaves and what is received arrives, each copy under its own id`() {
    inventoryService.addItem(trader, "apple", 5)
    val apples = held(apple)

    val arrived = inventoryService.exchange(trader, give = listOf(apple to 3), receive = listOf(sword.id to 2))!!

    assertEquals(apples - 3, held(apple))
    assertEquals(2, arrived.map { it.uniqueId }.toSet().size)
    arrived.forEach { copy ->
      assertEquals(sword.maxDurability, copy.durability)
      assertEquals(copy.uniqueId, inventoryService.heldInstance(trader, copy.uniqueId)?.id)
    }
  }

  @Test
  fun `nothing changes when the trader does not hold what it gives`() {
    val apples = held(apple)

    val arrived = inventoryService.exchange(trader, listOf(apple to apples + 1), listOf(sword.id to 1))

    assertNull(arrived)
    assertEquals(apples, held(apple))
  }

  @Test
  fun `a payout that fails keeps the payment`() {
    inventoryService.addItem(trader, "apple", 1)
    val apples = held(apple)

    assertThrows(ItemNotFoundException::class.java) {
      inventoryService.exchange(trader, listOf(apple to 1), listOf(UNKNOWN_ITEM to 1))
    }

    assertEquals(apples, held(apple))
  }

  private fun held(itemId: Long): Int {
    return inventoryService.freeAmount(trader, playerBestiaId = null, itemId)
  }

  private companion object {
    const val UNKNOWN_ITEM = -1L
  }
}
