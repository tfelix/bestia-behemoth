package net.bestia.zone.pantheon

import net.bestia.worldgen.core.GenRng
import net.bestia.zone.item.ecs.ItemTemplateRegistry
import net.bestia.zone.pantheon.persistence.TempleStock
import net.bestia.zone.pantheon.persistence.TempleStockRepository
import net.bestia.zone.world.WorldService
import net.bestia.zone.world.time.BestiaClock
import org.springframework.data.repository.findByIdOrNull
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

/**
 * What each temple holds of its god's favoured good. The priests use some of it every Bestia day; only the town's
 * masters fill it again. A row keeps the stock of one day, and the days since are reckoned when it is read. Off the
 * tick.
 */
@Service
class TempleStocks(
  private val repository: TempleStockRepository,
  private val temples: TempleTowns,
  private val patrons: TownPatrons,
  private val items: ItemTemplateRegistry,
  private val clock: BestiaClock,
  private val worldService: WorldService,
  private val config: TempleConfig,
) {

  /** The item a temple keeps, or null for a town without a temple. */
  fun goodOf(settlement: Int): Long? {
    if (settlement !in temples.all) return null
    val patron = patrons.of(settlement) ?: return null

    return items.idOf(DomainCustoms.of(patron.domain).favoured.templeGood)
  }

  /** Every temple's stock today. */
  @Transactional
  fun all(): Map<Int, Int> {
    val today = today()
    val stored = repository.findAll().associateBy { it.settlement }

    return temples.all.associateWith { town -> unitsOn(stored[town] ?: firstStockOf(town, today), today) }
  }

  @Transactional
  fun stockOf(settlement: Int): Int? {
    if (settlement !in temples.all) return null

    return unitsOn(storedOf(settlement, today()), today())
  }

  /** @return how many of [units] went in; a full temple takes no more */
  @Transactional
  fun fill(settlement: Int, units: Int): Int {
    if (settlement !in temples.all || units <= 0) return 0
    val today = today()
    val stock = storedOf(settlement, today)
    val before = unitsOn(stock, today)
    val after = minOf(config.stockFull, before + units)
    stock.units = after
    stock.asOfDay = today

    return after - before
  }

  private fun storedOf(settlement: Int, today: Long): TempleStock {
    return repository.findByIdOrNull(settlement) ?: firstStockOf(settlement, today)
  }

  /**
   * A temple first counted starts somewhere between asking and full, so the temples of a new world do not all
   * ask on the same day.
   */
  private fun firstStockOf(settlement: Int, today: Long): TempleStock {
    val share = GenRng.hashUnit(worldService.record.seed, settlement.toLong(), FIRST_STOCK_SALT)
    val units = config.asksBelow + (share * (config.stockFull - config.asksBelow)).toInt()

    return repository.save(TempleStock(settlement, units, today))
  }

  private fun unitsOn(stock: TempleStock, today: Long): Int {
    val used = (today - stock.asOfDay).coerceAtLeast(0) * config.usedPerDay

    return (stock.units - used).coerceAtLeast(0).toInt()
  }

  private fun today(): Long {
    return clock.now().absoluteDay.toLong()
  }

  private companion object {
    const val FIRST_STOCK_SALT = 0x7E3B1EL
  }
}
