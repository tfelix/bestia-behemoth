package net.bestia.zone.pantheon

import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory
import com.fasterxml.jackson.module.kotlin.registerKotlinModule
import io.mockk.every
import io.mockk.mockk
import net.bestia.worldgen.core.Domain
import net.bestia.zone.boot.ItemImporterBootRunner
import net.bestia.zone.item.ecs.ItemTemplateRegistry
import net.bestia.zone.pantheon.persistence.TempleStock
import net.bestia.zone.pantheon.persistence.TempleStockRepository
import net.bestia.zone.world.WorldService
import net.bestia.zone.world.time.BestiaClock
import net.bestia.zone.world.time.BestiaDateTime
import org.springframework.core.io.ClassPathResource
import java.util.Optional
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TempleStocksTest {

  private var today = BestiaDateTime(year = 1, month = 1, day = 1, hour = 12, minute = 0, second = 0)
  private val rows = HashMap<Int, TempleStock>()

  private val repository = mockk<TempleStockRepository> {
    every { findAll() } answers { rows.values.toList() }
    every { findById(any()) } answers { Optional.ofNullable(rows[firstArg()]) }
    every { save(any()) } answers { firstArg<TempleStock>().also { rows[it.settlement] = it } }
  }
  private val temples = mockk<TempleTowns> { every { all } returns setOf(TOWN, OTHER_TOWN) }
  private val patrons = mockk<TownPatrons> { every { of(any()) } answers { TownPatron(firstArg(), 0, Domain.HUNT, null) } }
  private val items = mockk<ItemTemplateRegistry> { every { idOf("arrow") } returns ARROW }
  private val clock = mockk<BestiaClock> { every { now() } answers { today } }
  private val worldService = mockk<WorldService> { every { record.seed } returns 1234L }
  private val config = TempleConfig(stockFull = 80, usedPerDay = 3, asksBelow = 20)

  private val stocks = TempleStocks(repository, temples, patrons, items, clock, worldService, config)

  @Test
  fun `a temple first counted starts between asking and full`() {
    val first = stocks.all()

    assertEquals(setOf(TOWN, OTHER_TOWN), first.keys)
    assertTrue(first.values.all { it in 20 until 80 })
  }

  @Test
  fun `the priests use some of the stock every day`() {
    val start = stocks.stockOf(TOWN)!!

    today = today.copy(day = 3)

    assertEquals(start - 6, stocks.stockOf(TOWN))
  }

  @Test
  fun `a temple never holds more than full`() {
    val start = stocks.stockOf(TOWN)!!

    assertEquals(80 - start, stocks.fill(TOWN, 200))
    assertEquals(80, stocks.stockOf(TOWN))
  }

  @Test
  fun `a filled stock is used up from the day it was filled`() {
    stocks.fill(TOWN, 200)
    today = today.copy(day = 11)

    assertEquals(50, stocks.stockOf(TOWN))
  }

  @Test
  fun `an empty temple stays empty`() {
    rows[TOWN] = TempleStock(TOWN, 5, asOfDay = today.absoluteDay.toLong() - 2)

    assertEquals(0, stocks.stockOf(TOWN))
  }

  @Test
  fun `a temple keeps the good its god favours`() {
    assertEquals(ARROW, stocks.goodOf(TOWN))
    assertNull(stocks.goodOf(NO_TEMPLE))
    assertNull(stocks.stockOf(NO_TEMPLE))
  }

  @Test
  fun `every temple good is a stackable item that is not bound`() {
    val templates = ClassPathResource("items.yml").inputStream.use {
      ObjectMapper(YAMLFactory()).registerKotlinModule()
        .readValue(it, ItemImporterBootRunner.ItemsYmlFile::class.java)
        .items
    }.associateBy { it.identifier }

    OfferingKind.entries.forEach { kind ->
      val good = requireNotNull(templates[kind.templeGood]) { "items.yml has no ${kind.templeGood}" }
      assertTrue(good.stackable != false && !good.bound, "${kind.templeGood} cannot be stocked")
    }
  }

  private companion object {
    const val TOWN = 3
    const val OTHER_TOWN = 4
    const val NO_TEMPLE = 5
    const val ARROW = 77L
  }
}
