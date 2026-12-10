package net.bestia.zone.cards.dealer

import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import net.bestia.zone.breeding.MovableClock
import net.bestia.zone.cards.CardsConfig
import net.bestia.zone.cards.persistence.CardDealerStock
import net.bestia.zone.cards.persistence.CardDealerStockRepository
import net.bestia.zone.item.ecs.ItemTemplateRegistry
import net.bestia.zone.persistence.AsyncJobExecutor
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertNull

class CardDealerStocksTest {

  private val repository = mockk<CardDealerStockRepository> {
    every { save(any<CardDealerStock>()) } answers { firstArg() }
  }
  private val items = mockk<ItemTemplateRegistry> {
    every { idOf("first_hunt_booster") } returns BOOSTER
  }
  private val asyncJobs = mockk<AsyncJobExecutor> {
    val job = slot<() -> Unit>()
    every { submit(any(), capture(job)) } answers { job.captured() }
  }
  // A Thursday.
  private val clock = MovableClock(Instant.parse("2026-12-10T12:00:00Z"))
  private val config = CardsConfig(dealer = CardsConfig.Dealer(weeklyStock = mapOf("first_hunt_booster" to 5)))
  private val stocks = CardDealerStocks(repository, items, asyncJobs, config, clock)

  @Test
  fun `a dealer sells only its weekly stock of boosters, and every dealer has its own`() {
    stocks.of(1).sold(BOOSTER, 3)

    assertEquals(2, stocks.of(1).left(BOOSTER))
    assertEquals(5, stocks.of(2).left(BOOSTER))
    verify { repository.save(match { it.settlementIndex == 1 && it.sold == 3 && it.weekStart == MONDAY }) }
  }

  @Test
  fun `goods without a weekly stock have no limit`() {
    assertNull(stocks.of(1).left(ALBUM))
  }

  @Test
  fun `the stock fills up again on Monday`() {
    stocks.of(1).sold(BOOSTER, 5)
    assertEquals(0, stocks.of(1).left(BOOSTER))

    clock.advance(Duration.ofDays(4))

    assertEquals(5, stocks.of(1).left(BOOSTER))
  }

  @Test
  fun `what was sold this week survives a restart`() {
    every { repository.findAll() } returns listOf(CardDealerStock(1, BOOSTER, MONDAY, 4))

    stocks.restoreAll()

    assertEquals(1, stocks.of(1).left(BOOSTER))
  }

  private companion object {
    const val BOOSTER = 950L
    const val ALBUM = 952L
    val MONDAY: LocalDate = LocalDate.parse("2026-12-07")
  }
}
