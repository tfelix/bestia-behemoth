package net.bestia.zone.pantheon

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.bestia.worldgen.core.Domain
import net.bestia.zone.economy.Commodity
import net.bestia.zone.economy.CommodityItems
import net.bestia.zone.ecs.core.World
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.honor.HonorAct
import net.bestia.zone.honor.HonorService
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.item.ecs.Inventory
import net.bestia.zone.item.ecs.ItemTemplateRegistry
import net.bestia.zone.item.material.ItemMaterial
import net.bestia.zone.item.meal.MealCatalog
import net.bestia.zone.item.persistence.Item
import net.bestia.zone.pantheon.TempleOfferings.Outcome
import net.bestia.zone.prop.device.DeviceBag
import net.bestia.zone.util.EntityId
import net.bestia.zone.world.time.BestiaClock
import net.bestia.zone.world.time.BestiaDateTime
import net.bestia.zone.worldevent.contract.ContributionLedger
import kotlin.test.Test
import kotlin.test.assertEquals

class TempleOfferingsTest {

  private var now = BestiaDateTime(year = 1, month = 1, day = 1, hour = 12, minute = 0, second = 0)
  private var feasting = false

  private val patrons = mockk<TownPatrons> {
    every { of(any()) } returns null
    every { of(TOWN) } returns TownPatron(TOWN, 0, Domain.HUNT, null)
  }
  private val calendar = mockk<FeastCalendar> {
    every { feastOn(any(), any()) } answers {
      if (feasting) Feast(FeastKind.PATRON, firstArg(), FEAST_START, null, mourning = false) else null
    }
  }
  private val clock = mockk<BestiaClock> { every { now() } answers { now } }
  private val honor = mockk<HonorService>(relaxed = true)
  private val ledger = ContributionLedger()
  private var isPaid = true
  private val bag = mockk<DeviceBag> {
    every { take(any(), any(), any(), any(), any(), any()) } answers {
      if (isPaid) arg<World.() -> Unit>(4).invoke(world)
      true
    }
  }
  private val items = mockk<ItemTemplateRegistry> {
    every { templateOf(any()) } returns null
    every { templateOf(ARROW) } returns template(ARROW, Item.ItemType.AMMO)
    every { templateOf(BREAD) } returns template(BREAD, Item.ItemType.USABLE)
    every { templateOf(HERB) } returns template(HERB, Item.ItemType.ETC)
    every { templateOf(SWORD) } returns template(SWORD, Item.ItemType.EQUIP)
    every { templateOf(COIN) } returns template(COIN, Item.ItemType.ETC)
    every { isBound(any()) } returns false
    every { baseLevelOf(any()) } answers { if (firstArg<Long>() == ARROW) 2 else 1 }
  }
  private val meals = mockk<MealCatalog> { every { isMeal(any()) } returns false }
  private val commodities = mockk<CommodityItems> {
    every { coinItemId() } returns COIN
    every { commodityOf(any()) } returns null
    every { commodityOf(BREAD) } returns Commodity("bread", "bread", 6.0, 0.1, 3.0, 0.5, null)
  }
  private val offerings = TempleOfferings(patrons, calendar, clock, honor, ledger, bag, items, meals, commodities)
  private val world = testWorld()

  @Test
  fun `only what stacks can be offered, never gear or coin`() {
    assertEquals(listOf(ARROW, BREAD, HERB), offerings.offerable(world, master()))
  }

  @Test
  fun `a feast offering scores its worth, twice over for what the god favours`() {
    val master = master()
    feasting = true

    assertEquals(Outcome.Scored(40, favoured = true), offerings.offer(world, master, TOWN, ARROW))
    assertEquals(Outcome.Scored(10, favoured = false), offerings.offer(world, master, TOWN, HERB))
    assertEquals(50.0, ledger.sharesOf(TempleOfferings.contestKey(TOWN, FEAST_START)).single().first.total)
  }

  @Test
  fun `an offering scores nothing when the database does not hold it`() {
    val master = master()
    feasting = true
    isPaid = false

    offerings.offer(world, master, TOWN, ARROW)

    assertEquals(emptyList(), ledger.sharesOf(TempleOfferings.contestKey(TOWN, FEAST_START)))
  }

  @Test
  fun `food laid down at dusk keeps the custom once a day`() {
    val master = master()
    now = now.copy(hour = 21)

    assertEquals(Outcome.KeptCustom, offerings.offer(world, master, TOWN, BREAD))
    assertEquals(Outcome.Accepted, offerings.offer(world, master, TOWN, BREAD))
    verify(exactly = 1) { honor.recordWith(any(), HonorAct.KEEP_CUSTOM, master, TOWN) }
  }

  @Test
  fun `food at noon or anything else at dusk is only accepted`() {
    val master = master()

    assertEquals(Outcome.Accepted, offerings.offer(world, master, TOWN, BREAD))
    now = now.copy(hour = 21)
    assertEquals(Outcome.Accepted, offerings.offer(world, master, TOWN, HERB))
    verify(exactly = 0) { honor.recordWith(any(), any(), any(), any()) }
  }

  @Test
  fun `what is not carried cannot be offered, and a godless town takes nothing`() {
    val master = master()

    assertEquals(Outcome.NotHeld, offerings.offer(world, master, TOWN, SWORD))
    assertEquals(Outcome.NoGod, offerings.offer(world, master, OTHER_TOWN, ARROW))
  }

  private fun master(): EntityId {
    return world.createEntity { id ->
      add(id, Master(masterId = id * 10, name = "Pilgrim"))
      add(
        id,
        Inventory(
          mutableListOf(
            Inventory.Item(COIN, 50), Inventory.Item(ARROW, 20), Inventory.Item(BREAD, 2), Inventory.Item(HERB, 1),
            Inventory.Item(SWORD, 1, uniqueId = 900L, stackable = false),
          ),
        ),
      )
    }
  }

  private fun template(id: Long, type: Item.ItemType): ItemTemplateRegistry.Template {
    return ItemTemplateRegistry.Template(id, 1, 1, type != Item.ItemType.EQUIP, 0, ItemMaterial.entries.first(), type)
  }

  private companion object {
    const val TOWN = 3
    const val OTHER_TOWN = 99
    const val FEAST_START = 600L

    const val COIN = 1L
    const val ARROW = 10L
    const val BREAD = 11L
    const val HERB = 12L
    const val SWORD = 13L
  }
}
