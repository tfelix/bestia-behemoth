package net.bestia.zone.pantheon

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.bestia.worldgen.core.Actor
import net.bestia.worldgen.core.ActorType
import net.bestia.zone.ecs.core.World
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.entity.observe.WorldTarget
import net.bestia.zone.item.container.InventoryService
import net.bestia.zone.item.ecs.Inventory
import net.bestia.zone.quest.ObjectiveKind
import net.bestia.zone.quest.ObjectiveScope
import net.bestia.zone.quest.QuestObjective
import net.bestia.zone.quest.QuestService
import net.bestia.zone.quest.QuestStatus
import net.bestia.zone.quest.QuestView
import net.bestia.zone.questgen.ending.QuestRewards
import net.bestia.zone.questgen.ending.QuestRewards.TempleShare
import net.bestia.zone.questgen.offer.QuestOffers
import net.bestia.zone.questgen.persistence.StoredQuestPlan
import net.bestia.zone.questgen.persistence.StoredQuestPlanRepository
import net.bestia.zone.questgen.plan.QuestPlan
import net.bestia.zone.questgen.seed.QuestSeed
import net.bestia.zone.questgen.templeNeedPlan
import net.bestia.zone.text.TextRef
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** A forgotten god wants 10 of its good at the temple of Hale, after the shrine. A master carries 6. */
class ForgottenGodOfferingsTest {

  private val ecs = testWorld()
  private val bag = Inventory(mutableListOf(Inventory.Item(itemId = GOOD, amount = 6)))
  private val master = ecs.createEntity { id -> add(id, bag) }
  private val view = mockk<WorldView> {
    every { read<Any?>(any()) } answers { firstArg<World.() -> Any?>().invoke(ecs) }
    every { post(any()) } answers { firstArg<World.() -> Unit>().invoke(ecs) }
  }

  private val offering = QuestObjective(
    ObjectiveKind.BRING, ObjectiveScope.SHARED, 10, itemId = GOOD, target = WorldTarget.idol(HALE), text = TextRef("QUESTGEN_STEP_OFFER_GOD_NEAREST"),
  )
  private val stored = StoredQuestPlan(templeNeedPlan(town = HALE, good = GOOD, amount = 20)).let { temple ->
    val seed = QuestSeed(
      QuestSeed.Kind.FORGOTTEN_GOD, Actor(ActorType.DEITY, GOD), listOf(SHRINE, Actor(ActorType.SETTLEMENT, HALE)),
      QuestSeed.Uniqueness.SHARED, materials = listOf(QuestSeed.Need(STONE, 20), QuestSeed.Need(GOOD, 20)),
    )
    val steps = temple.plan.steps + QuestPlan.Step("offer_god_nearest", offering)
    StoredQuestPlan(temple.plan.copy(seed = seed, steps = steps)).apply {
      state = StoredQuestPlan.State.RUNNING
      questId = QUEST
    }
  }
  private val plans = mockk<StoredQuestPlanRepository> { every { findAllByStateIn(any()) } answers { listOf(stored) } }
  private val quests = mockk<QuestService> {
    every { holdersOf(QUEST) } returns setOf(MASTER)
    every { objectivesOf(QUEST) } returns listOf(offering, offering)
    every { advanceShared(QUEST, OFFERING, any(), MASTER) } answers { thirdArg() }
  }
  private val inventory = mockk<InventoryService> { every { consumeAll(MASTER, any()) } returns true }
  private var shrineStands = true
  private val raised = mockk<RaisedIdols> { every { isRaised(SHRINE) } answers { shrineStands } }
  private val rewards = mockk<QuestRewards>(relaxed = true)
  private val ending = mockk<ForgottenGodEnding>(relaxed = true)

  private val offerings = ForgottenGodOfferings(plans, quests, inventory, raised, ending, rewards, mockk(relaxed = true), view)

  @Test
  fun `no temple takes offerings for the god while its shrine lies fallen`() {
    shrineStands = false

    assertNull(offerings.wantedAt(HALE))
    assertNull(offerings.offer(MASTER, master, HALE))
  }

  @Test
  fun `a master hands the priest what they carry of the god's good, and is paid a share`() {
    every { quests.viewFor(MASTER, QUEST) } returnsMany listOf(view(progress = 0, QuestStatus.OPEN), view(progress = 6, QuestStatus.OPEN))

    assertEquals(ForgottenGodOfferings.Wanted(GOD, GOOD, 10), offerings.wantedAt(HALE))
    assertNull(offerings.wantedAt(OTHER_TOWN), "no step points at that temple")
    val offered = offerings.offer(MASTER, master, HALE)

    assertEquals(ForgottenGodOfferings.Offered(6, remembered = false), offered)
    verify { quests.advanceShared(QUEST, OFFERING, 6, MASTER) }
    verify { rewards.payTempleShare(any(), master, MASTER, stored.plan, TempleShare(6, 0, 10)) }
    assertEquals(StoredQuestPlan.State.RUNNING, stored.state)
    verify(exactly = 0) { ending.remember(any(), any()) }
    assertEquals(0, bag.getItems().sumOf { it.amount }, "the live bag follows the database")
  }

  @Test
  fun `the last offering anywhere ends the request, and the god is remembered`() {
    every { quests.viewFor(MASTER, QUEST) } returnsMany listOf(view(progress = 4, QuestStatus.OPEN), view(progress = 10, QuestStatus.COMPLETED))

    assertEquals(ForgottenGodOfferings.Offered(6, remembered = true), offerings.offer(MASTER, master, HALE))
    assertEquals(StoredQuestPlan.State.ENDED, stored.state)
    verify { ending.remember(stored.plan.seed, QUEST) }
  }

  private fun view(progress: Int, status: QuestStatus): QuestView {
    val wanted = QuestView.Objective(ObjectiveKind.BRING, ObjectiveScope.SHARED, GOOD, null, null, required = 10, progress = progress, yours = 0)

    return mockk {
      every { this@mockk.status } returns status
      every { objectives } returns listOf(wanted, wanted)
    }
  }

  private companion object {
    const val QUEST = 70L
    const val MASTER = 9L
    const val GOD = 2
    const val HALE = 6
    const val OTHER_TOWN = 7
    const val OFFERING = 1
    const val STONE = 41L
    const val GOOD = 30L
    val SHRINE = Actor(ActorType.SITE, 4)
  }
}
