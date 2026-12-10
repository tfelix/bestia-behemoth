package net.bestia.zone.cards.dealer

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.zone.cards.CardsConfig
import net.bestia.zone.cards.persistence.CardDealerStock
import net.bestia.zone.cards.persistence.CardDealerStockRepository
import net.bestia.zone.economy.shop.FixedPriceStock
import net.bestia.zone.item.ecs.ItemTemplateRegistry
import net.bestia.zone.persistence.AsyncJobExecutor
import org.springframework.stereotype.Service
import java.time.Clock
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.temporal.TemporalAdjusters

/**
 * What each card dealer has left to sell this week. Packs are scarce by design, so the stock is a real ISO week
 * in UTC and survives a restart. Kept in memory, written behind. Tick thread only.
 */
@Service
class CardDealerStocks(
  private val stocks: CardDealerStockRepository,
  private val items: ItemTemplateRegistry,
  private val asyncJobExecutor: AsyncJobExecutor,
  private val config: CardsConfig,
  private val clock: Clock = Clock.systemUTC(),
) {

  private val byKey = HashMap<CardDealerStock.Key, CardDealerStock>()

  fun restoreAll() {
    byKey.clear()
    stocks.findAll().forEach { byKey[CardDealerStock.Key(it.settlementIndex, it.itemId)] = it }
    LOG.info { "Restored ${byKey.size} card dealer stock rows" }
  }

  fun of(settlementIndex: Int): FixedPriceStock {
    return DealerStock(settlementIndex)
  }

  private inner class DealerStock(private val settlementIndex: Int) : FixedPriceStock {

    override fun left(itemId: Long): Int? {
      val weekly = weeklyStockOf(itemId) ?: return null

      return (weekly - soldThisWeek(itemId)).coerceAtLeast(0)
    }

    override fun sold(itemId: Long, amount: Int) {
      if (weeklyStockOf(itemId) == null) return

      val week = currentWeekStart()
      val row = byKey.getOrPut(CardDealerStock.Key(settlementIndex, itemId)) {
        CardDealerStock(settlementIndex, itemId, week, 0)
      }
      if (row.weekStart != week) {
        row.weekStart = week
        row.sold = 0
      }
      row.sold += amount

      val saved = CardDealerStock(row.settlementIndex, row.itemId, row.weekStart, row.sold)
      asyncJobExecutor.submit(JOB_KEY) { stocks.save(saved) }
    }

    private fun soldThisWeek(itemId: Long): Int {
      val row = byKey[CardDealerStock.Key(settlementIndex, itemId)] ?: return 0

      return if (row.weekStart == currentWeekStart()) row.sold else 0
    }
  }

  private fun weeklyStockOf(itemId: Long): Int? {
    return config.dealer.weeklyStock.entries.firstOrNull { items.idOf(it.key) == itemId }?.value
  }

  private fun currentWeekStart(): LocalDate {
    return LocalDate.now(clock.withZone(ZoneOffset.UTC)).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
  }

  private companion object {
    val LOG = KotlinLogging.logger { }
    const val JOB_KEY = "card-dealer-stock"
  }
}
