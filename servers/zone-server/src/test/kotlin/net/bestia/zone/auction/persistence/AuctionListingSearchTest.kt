package net.bestia.zone.auction.persistence

import jakarta.persistence.EntityManager
import jakarta.persistence.EntityManagerFactory
import net.bestia.zone.auction.AuctionCategory
import net.bestia.zone.item.container.InventoryService
import net.bestia.zone.item.container.ReservedItem
import net.bestia.zone.item.persistence.ItemContainer
import net.bestia.zone.item.persistence.ItemRepository
import org.hibernate.SessionFactory
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.data.domain.PageRequest
import org.springframework.test.context.ActiveProfiles
import org.springframework.transaction.support.TransactionTemplate
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@SpringBootTest
@ActiveProfiles("no-socket", "test")
class AuctionListingSearchTest {

  @Autowired
  private lateinit var listings: AuctionListingRepository

  @Autowired
  private lateinit var inventoryService: InventoryService

  @Autowired
  private lateinit var itemRepository: ItemRepository

  @Autowired
  private lateinit var entityManager: EntityManager

  @Autowired
  private lateinit var entityManagerFactory: EntityManagerFactory

  @Autowired
  private lateinit var transactions: TransactionTemplate

  @Test
  fun `the cheapest per unit comes first, whatever the size of the lot`() {
    rolledBack {
      put(price = 100, amount = 1)
      put(price = 150, amount = 10)
      put(price = 90, amount = 3)

      assertEquals(listOf(150L, 90L, 100L), firstPage().map { it.price })
    }
  }

  @Test
  fun `a page of different goods is read with a few statements`() {
    rolledBack {
      repeat(PAGE) { put(price = 100L + it, amount = 1) }
      entityManager.flush()
      entityManager.clear()

      val statements = statementsOf {
        assertEquals(PAGE, firstPage().map { ReservedItem.of(it.container.slots.single(), it.itemLevel) }.size)
      }

      assertTrue(statements < PAGE, "$statements statements for a page of $PAGE listings")
    }
  }

  private fun firstPage(): List<AuctionListing> {
    return listings.search(
      category = null, minLevel = 0, maxLevel = Int.MAX_VALUE, anyItem = true, itemIds = listOf(-1L),
      sellerMasterId = SELLER, withEssence = false, anyEssenceSpecies = true, essenceBestiaIds = listOf(-1L),
      essenceTier = null, now = Instant.EPOCH, startTowns = true, houseIds = listOf(-1L), PageRequest.of(0, PAGE),
    ).content
  }

  /** One unique copy each, whatever [amount] says: only the price per unit matters here. */
  private fun put(price: Long, amount: Int) {
    val copy = itemRepository.findAll().first { !it.stackable }
    val container = ItemContainer(ItemContainer.Type.STORAGE)
    inventoryService.grantInto(container, copy.id, amount = 1)

    listings.save(
      AuctionListing(
        sellerMasterId = SELLER, sellerName = "Ada", itemId = copy.id, amount = amount, itemLevel = 1,
        category = AuctionCategory.of(copy), price = price, townName = "Oakhold",
        expiresAt = Instant.now().plusSeconds(3_600), container = container,
      )
    )
  }

  private fun statementsOf(block: () -> Unit): Long {
    val statistics = entityManagerFactory.unwrap(SessionFactory::class.java).statistics
    statistics.isStatisticsEnabled = true
    try {
      val before = statistics.prepareStatementCount
      block()
      return statistics.prepareStatementCount - before
    } finally {
      statistics.isStatisticsEnabled = false
    }
  }

  private fun rolledBack(block: () -> Unit) {
    transactions.executeWithoutResult { status ->
      block()
      status.setRollbackOnly()
    }
  }

  private companion object {
    /** No such master exists, so the listings of other tests stay out of the page. */
    const val SELLER = -77L
    const val PAGE = 20
  }
}
