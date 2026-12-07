package net.bestia.zone.pantheon.deed

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import net.bestia.zone.ecs.core.World
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.item.container.InventoryService
import net.bestia.zone.item.ecs.Inventory
import net.bestia.zone.pantheon.TempleRequests
import net.bestia.zone.pantheon.TempleStocks
import net.bestia.zone.pantheon.TempleTowns
import net.bestia.zone.pantheon.persistence.TempleDeed
import net.bestia.zone.pantheon.persistence.TempleDeedRepository
import net.bestia.zone.questgen.QuestgenConfig
import net.bestia.zone.questgen.persistence.StoredQuestPlan
import net.bestia.zone.questgen.templeNeedPlan

class TempleDeedsTest {

  private val rows = ArrayList<TempleDeed>()
  private val repository = mockk<TempleDeedRepository> {
    every { existsByMasterIdAndQuestIdAndKindAndSubject(any(), any(), any(), any()) } answers {
      rows.any { it.masterId == arg<Long>(0) && it.questId == arg<Long>(1) && it.kind == arg(2) && it.subject == arg<Long>(3) }
    }
    every { save(any()) } answers { firstArg<TempleDeed>().also { rows += it } }
    every { findAllByMasterIdAndQuestIdAndKindAndCountedFalse(any(), any(), any()) } answers {
      rows.filter { it.masterId == arg<Long>(0) && it.questId == arg<Long>(1) && it.kind == arg(2) && !it.counted }
    }
  }
  private val request = StoredQuestPlan(templeNeedPlan(town = HALE, good = BREAD, amount = 60)).apply { questId = QUEST }
  private val requests = mockk<TempleRequests> {
    every { openOf(any()) } returns null
    every { openOf(HALE) } returns request
    every { countDeed(any(), any(), any(), any()) } answers { arg(3) }
  }

  private val ecs = testWorld()
  private val bag = Inventory(mutableListOf(Inventory.Item(itemId = BREAD, amount = 30)))
  private val masterEntity = ecs.createEntity { id -> add(id, bag) }
  private val view = mockk<WorldView> {
    every { read<Any?>(any()) } answers { firstArg<World.() -> Any?>().invoke(ecs) }
    every { post(any()) } answers { firstArg<World.() -> Unit>().invoke(ecs) }
  }
  private val temples = mockk<TempleTowns> {
    every { neighboursOf(any(), 3) } returns emptyList()
    every { neighboursOf(HALE, 3) } returns listOf(DUNMERE, BROOK, FENN)
  }
  private val stocks = mockk<TempleStocks>(relaxed = true) {
    every { goodOf(DUNMERE) } returns BREAD
    every { goodOf(BROOK) } returns ARROW
  }
  private val inventory = mockk<InventoryService> { every { consumeAll(MASTER, any()) } returns true }

  private val deeds = TempleDeeds(repository, requests, temples, stocks, inventory, view, QuestgenConfig(templeHuntUnits = 10))

  @Test
  fun `bread for Hale brought to a neighbour counts for Hale and fills a temple that keeps bread too`() {
    every { requests.openTowns() } returns setOf(HALE)
    every { requests.stillWanted(HALE) } returns 25

    assertEquals(listOf(HALE), deeds.askingNeighboursOf(DUNMERE))
    assertEquals(25, deeds.bringGoods(MASTER, masterEntity, HALE, DUNMERE))

    verify { inventory.consumeAll(MASTER, listOf(BREAD to 25)) }
    verify { requests.countDeed(MASTER, masterEntity, HALE, 25) }
    verify { stocks.fill(DUNMERE, 25) }
    assertEquals(5, bag.getItems().sumOf { it.amount }, "the live bag follows the database")
  }

  @Test
  fun `a temple that keeps another good takes the goods in Hale's name only, and a far temple takes none`() {
    every { requests.openTowns() } returns setOf(HALE)
    every { requests.stillWanted(HALE) } returns 60

    assertEquals(30, deeds.bringGoods(MASTER, masterEntity, HALE, BROOK))
    verify(exactly = 0) { stocks.fill(BROOK, any()) }

    assertEquals(0, deeds.bringGoods(MASTER, masterEntity, HALE, FAR))
  }

  @Test
  fun `the priest counts each pack hunted for the request once`() {
    deeds.hunted(MASTER, HALE, DEN)
    deeds.hunted(MASTER, HALE, DEN)
    deeds.hunted(MASTER, HALE, OTHER_DEN)
    assertTrue(deeds.hasHuntsToTell(MASTER, HALE))

    assertEquals(20, deeds.tellHunts(MASTER, MASTER_ENTITY, HALE))

    verify { requests.countDeed(MASTER, MASTER_ENTITY, HALE, 20) }
    assertFalse(deeds.hasHuntsToTell(MASTER, HALE))
  }

  @Test
  fun `a hunt while the temple asks for nothing is no deed`() {
    deeds.hunted(MASTER, DUNMERE, DEN)

    assertEquals(emptyList(), rows)
  }

  private companion object {
    const val QUEST = 70L
    const val MASTER = 80L
    const val MASTER_ENTITY = 800L
    const val HALE = 1
    const val DUNMERE = 2
    const val DEN = 10L
    const val OTHER_DEN = 11L
    const val BROOK = 3
    const val FENN = 4
    const val FAR = 5
    const val BREAD = 30L
    const val ARROW = 31L
  }
}
