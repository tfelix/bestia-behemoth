package net.bestia.zone.pantheon

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import net.bestia.worldgen.core.Actor
import net.bestia.worldgen.core.ActorType
import net.bestia.zone.ecs.core.World
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.entity.StaticEntityKind
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.item.container.InventoryService
import net.bestia.zone.item.ecs.Inventory
import net.bestia.zone.prop.WorldObjectSite
import net.bestia.zone.quest.ObjectiveKind
import net.bestia.zone.quest.ObjectiveScope
import net.bestia.zone.quest.QuestService
import net.bestia.zone.quest.QuestStatus
import net.bestia.zone.quest.QuestView
import net.bestia.zone.questgen.ending.QuestRewards
import net.bestia.zone.questgen.ending.QuestRewards.TempleShare
import net.bestia.zone.questgen.offer.QuestOffers
import net.bestia.zone.questgen.persistence.StoredQuestPlan
import net.bestia.zone.questgen.persistence.StoredQuestPlanRepository
import net.bestia.zone.questgen.seed.QuestSeed
import net.bestia.zone.questgen.templeNeedPlan

/** The idol of the ruin Old Hale wants 20 cut stone and 20 bread. A master carries 30 stone and 5 bread. */
class IdolDeliveriesTest {

  private val ecs = testWorld()
  private val bag = Inventory(mutableListOf(Inventory.Item(itemId = STONE, amount = 30), Inventory.Item(itemId = BREAD, amount = 5)))
  private val master = ecs.createEntity { id -> add(id, bag) }
  private val view = mockk<WorldView> {
    every { read<Any?>(any()) } answers { firstArg<World.() -> Any?>().invoke(ecs) }
    every { post(any()) } answers { firstArg<World.() -> Unit>().invoke(ecs) }
  }

  private val stored = StoredQuestPlan(templeNeedPlan(town = HALE, good = BREAD, amount = 20)).let { temple ->
    val seed = QuestSeed(
      QuestSeed.Kind.IDOL_RESTORE, Actor(ActorType.SETTLEMENT, RUIN), others = listOf(Actor(ActorType.SETTLEMENT, HALE)),
      uniqueness = QuestSeed.Uniqueness.SHARED, materials = listOf(QuestSeed.Need(STONE, 20), QuestSeed.Need(BREAD, 20)),
    )
    StoredQuestPlan(temple.plan.copy(seed = seed)).apply {
      state = StoredQuestPlan.State.OFFERED
      questId = QUEST
    }
  }
  private val plans = mockk<StoredQuestPlanRepository> { every { findAllByStateIn(any()) } answers { listOf(stored) } }
  private val quests = mockk<QuestService> {
    every { holdersOf(QUEST) } returns emptySet()
    every { accept(MASTER, QUEST) } returns null
    every { advanceShared(QUEST, any(), any(), MASTER) } answers { thirdArg() }
    every { contributorsOf(QUEST) } returns setOf(MASTER)
  }
  private val inventory = mockk<InventoryService> { every { consumeAll(MASTER, any()) } returns true }
  private val furnishings = mockk<TempleFurnishings> {
    every { idolOf(Actor(ActorType.SETTLEMENT, RUIN)) } returns WorldObjectSite(StaticEntityKind.FALLEN_IDOL, 0, IDOL_AT, 4, 10, 0f)
    every { idolOf(SANCTUARY) } returns WorldObjectSite(StaticEntityKind.FALLEN_IDOL, 0, SHRINE_AT, 4, 10, 0f)
  }
  private val raising = mockk<IdolRaising>(relaxed = true)
  private val favours = mockk<TempleFavours>(relaxed = true)
  private val rewards = mockk<QuestRewards>(relaxed = true)
  private val offers = mockk<QuestOffers>(relaxed = true)

  private val deliveries = IdolDeliveries(plans, quests, inventory, furnishings, raising, favours, rewards, offers, view)

  @Test
  fun `a master lays down what the idol still needs, and hears what is missing`() {
    every { quests.viewFor(MASTER, QUEST) } returnsMany listOf(view(0, 0, QuestStatus.OPEN), view(20, 5, QuestStatus.OPEN))

    val laid = deliveries.layDown(MASTER, master, IDOL_AT)!!

    assertEquals(25, laid.given)
    assertEquals(listOf(STONE to 0, BREAD to 15), laid.missing)
    verify { inventory.consumeAll(MASTER, listOf(STONE to 20, BREAD to 5)) }
    verify { quests.accept(MASTER, QUEST) }
    verify { rewards.payTempleShare(any(), master, MASTER, stored.plan, TempleShare(25, 0, 40)) }
    verify(exactly = 0) { raising.raise(any()) }
    assertEquals(StoredQuestPlan.State.RUNNING, stored.state)
    assertEquals(10, bag.getItems().sumOf { it.amount }, "the live bag follows the database")
  }

  @Test
  fun `the last of it raises the idol, and its god favours everyone who helped`() {
    every { quests.viewFor(MASTER, QUEST) } returnsMany listOf(view(20, 15, QuestStatus.OPEN), view(20, 20, QuestStatus.COMPLETED))

    val laid = deliveries.layDown(MASTER, master, IDOL_AT)!!

    assertEquals(true, laid.raised)
    verify { raising.raise(Actor(ActorType.SETTLEMENT, RUIN)) }
    verify { favours.grant(setOf(MASTER), RUIN) }
    assertEquals(StoredQuestPlan.State.ENDED, stored.state)
  }

  @Test
  fun `a forgotten god's shrine stands again, though no town keeps the god to favour anyone`() {
    val seed = stored.plan.seed.copy(kind = QuestSeed.Kind.FORGOTTEN_GOD, subject = Actor(ActorType.DEITY, 3), others = listOf(SANCTUARY, Actor(ActorType.SETTLEMENT, HALE)))
    val shrine = StoredQuestPlan(stored.plan.copy(seed = seed)).apply { questId = QUEST }
    every { plans.findAllByStateIn(any()) } returns listOf(shrine)
    every { quests.viewFor(MASTER, QUEST) } returnsMany listOf(view(20, 15, QuestStatus.OPEN), view(20, 20, QuestStatus.COMPLETED))

    assertNull(deliveries.layDown(MASTER, master, IDOL_AT), "the ruin's idol is not the shrine")
    val laid = deliveries.layDown(MASTER, master, SHRINE_AT)!!

    assertEquals(true, laid.raised)
    verify { raising.raise(SANCTUARY) }
    verify(exactly = 0) { favours.grant(any(), any()) }
  }

  @Test
  fun `an idol nobody asks for takes nothing`() {
    assertNull(deliveries.layDown(MASTER, master, Vec3L(0, 0, 0)))
  }

  private fun view(stone: Int, bread: Int, status: QuestStatus): QuestView {
    fun wanted(item: Long, progress: Int) = QuestView.Objective(
      ObjectiveKind.DELIVER_ITEM, ObjectiveScope.SHARED, item, null, null, required = 20, progress = progress, yours = 0,
    )

    return mockk {
      every { this@mockk.status } returns status
      every { objectives } returns listOf(wanted(STONE, stone), wanted(BREAD, bread))
    }
  }

  private companion object {
    const val QUEST = 70L
    const val MASTER = 9L
    const val HALE = 6
    const val RUIN = 12
    const val STONE = 41L
    const val BREAD = 30L
    val IDOL_AT = Vec3L(100, 200, 5)
    val SHRINE_AT = Vec3L(300, 200, 5)
    val SANCTUARY = Actor(ActorType.SITE, 8)
  }
}
