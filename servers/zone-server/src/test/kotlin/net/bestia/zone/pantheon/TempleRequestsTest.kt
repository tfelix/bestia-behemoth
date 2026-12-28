package net.bestia.zone.pantheon

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlin.test.Test
import kotlin.test.assertEquals
import net.bestia.worldgen.core.ActorType
import net.bestia.zone.ecs.core.World
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.ecs.core.testWorld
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

class TempleRequestsTest {

  private val ecs = testWorld()
  private val view = mockk<WorldView> { every { post(any()) } answers { firstArg<World.() -> Unit>().invoke(ecs) } }
  private val quests = mockk<QuestService> {
    every { contributorsOf(QUEST) } returns setOf(MASTER, OTHER_MASTER)
    every { holdersOf(QUEST) } returns emptySet()
    every { accept(MASTER, QUEST) } returns null
    every { advanceShared(QUEST, 0, any(), MASTER) } answers { minOf(thirdArg<Int>(), 25) }
  }
  private val offers = mockk<QuestOffers>(relaxed = true)
  private val temples = mockk<TempleStocks>(relaxed = true)
  private val favours = mockk<TempleFavours>(relaxed = true)
  private val rewards = mockk<QuestRewards>(relaxed = true)

  private val stored = StoredQuestPlan(templeNeedPlan(town = HALE, good = BREAD, amount = 40)).apply {
    state = StoredQuestPlan.State.OFFERED
    questId = QUEST
  }
  private val plans = mockk<StoredQuestPlanRepository> {
    every { findAllBySeedKindAndSubjectTypeAndSubjectIndex(QuestSeed.Kind.TEMPLE_NEED, ActorType.SETTLEMENT, any()) } returns emptyList()
    every { findAllBySeedKindAndSubjectTypeAndSubjectIndex(QuestSeed.Kind.TEMPLE_NEED, ActorType.SETTLEMENT, HALE) } answers { listOf(stored) }
  }

  private val requests = TempleRequests(plans, offers, quests, temples, favours, rewards, view, mockk(relaxed = true))
  private val share = TempleShare(given = 10, givenBefore = 0, required = 40)

  @Test
  fun `work for the temple fills its stock, pays a share and keeps the request up until it is full`() {
    requests.record(stored, MASTER, MASTER_ENTITY, share, complete = false)

    verify { temples.fill(HALE, 10) }
    verify { rewards.payTempleShare(any(), MASTER_ENTITY, MASTER, stored.plan, share) }
    verify(exactly = 0) { favours.grant(any(), any()) }
    assertEquals(StoredQuestPlan.State.RUNNING, stored.state)
  }

  @Test
  fun `the last unit puts every helper in the god's favour`() {
    requests.record(stored, MASTER, MASTER_ENTITY, share, complete = true)

    verify { favours.grant(setOf(MASTER, OTHER_MASTER), HALE) }
    assertEquals(StoredQuestPlan.State.ENDED, stored.state)
  }

  @Test
  fun `a deed joins the master to the request and counts as units of the good`() {
    every { quests.viewFor(MASTER, QUEST) } returnsMany listOf(view(yours = 0, status = QuestStatus.OPEN), view(yours = 10, status = QuestStatus.OPEN))

    assertEquals(10, requests.countDeed(MASTER, MASTER_ENTITY, HALE, 10))

    verify { quests.accept(MASTER, QUEST) }
    verify { temples.fill(HALE, 10) }
    verify { rewards.payTempleShare(any(), MASTER_ENTITY, MASTER, stored.plan, TempleShare(10, 0, 40)) }
  }

  @Test
  fun `a deed counts no more than the temple still wants, and nothing where it asks for nothing`() {
    every { quests.viewFor(MASTER, QUEST) } returnsMany listOf(view(yours = 0, status = QuestStatus.OPEN), view(yours = 25, status = QuestStatus.COMPLETED))

    assertEquals(25, requests.countDeed(MASTER, MASTER_ENTITY, HALE, 30))
    verify { favours.grant(setOf(MASTER, OTHER_MASTER), HALE) }

    assertEquals(0, requests.countDeed(MASTER, MASTER_ENTITY, DUNMERE, 10))
  }

  private fun view(yours: Int, status: QuestStatus): QuestView {
    return mockk {
      every { this@mockk.status } returns status
      every { objectives } returns listOf(mockk objective@{ every { this@objective.yours } returns yours; every { required } returns 40 })
    }
  }

  private companion object {
    const val DUNMERE = 7
    const val QUEST = 70L
    const val MASTER = 9L
    const val OTHER_MASTER = 10L
    const val MASTER_ENTITY = 900L
    const val HALE = 6
    const val BREAD = 30L
  }
}
