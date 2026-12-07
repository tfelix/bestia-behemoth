package net.bestia.zone.pantheon

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlin.test.Test
import kotlin.test.assertEquals
import net.bestia.zone.ecs.core.World
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.quest.QuestService
import net.bestia.zone.questgen.ending.QuestRewards
import net.bestia.zone.questgen.ending.QuestRewards.TempleShare
import net.bestia.zone.questgen.persistence.StoredQuestPlan
import net.bestia.zone.questgen.templeNeedPlan

class TempleRequestsTest {

  private val ecs = testWorld()
  private val view = mockk<WorldView> { every { post(any()) } answers { firstArg<World.() -> Unit>().invoke(ecs) } }
  private val quests = mockk<QuestService> { every { contributorsOf(QUEST) } returns setOf(MASTER, OTHER_MASTER) }
  private val temples = mockk<TempleStocks>(relaxed = true)
  private val favours = mockk<TempleFavours>(relaxed = true)
  private val rewards = mockk<QuestRewards>(relaxed = true)

  private val requests = TempleRequests(quests, temples, favours, rewards, view, mockk(relaxed = true))

  private val stored = StoredQuestPlan(templeNeedPlan(town = HALE, good = BREAD, amount = 40)).apply {
    state = StoredQuestPlan.State.OFFERED
    questId = QUEST
  }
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

  private companion object {
    const val QUEST = 70L
    const val MASTER = 9L
    const val OTHER_MASTER = 10L
    const val MASTER_ENTITY = 900L
    const val HALE = 6
    const val BREAD = 30L
  }
}
