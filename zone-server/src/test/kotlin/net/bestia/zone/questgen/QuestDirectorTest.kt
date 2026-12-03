package net.bestia.zone.questgen

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.bestia.zone.entity.observe.WorldTarget
import net.bestia.zone.quest.QuestService
import net.bestia.zone.quest.QuestStatus
import net.bestia.zone.questgen.board.TownBoardPosts
import net.bestia.zone.questgen.offer.QuestDirector
import net.bestia.zone.questgen.offer.QuestOffers
import net.bestia.zone.questgen.offer.TownQuestLevels
import net.bestia.zone.questgen.persistence.StoredQuestPlan
import net.bestia.zone.questgen.persistence.StoredQuestPlan.State
import net.bestia.zone.questgen.persistence.StoredQuestPlanRepository
import net.bestia.zone.questgen.seed.QuestSeed
import net.bestia.zone.questgen.seed.QuestSeedSource
import net.bestia.zone.townsfolk.ecs.TownsfolkIdentity
import net.bestia.zone.world.settlement.SettlementSiteIndex
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class QuestDirectorTest {

  private val stored = ArrayList<StoredQuestPlan>()

  private val plans = mockk<StoredQuestPlanRepository> {
    every { findAllByState(any()) } answers { stored.filter { it.state == firstArg<State>() } }
    every { findAllByStateIn(any()) } answers { stored.filter { it.state in firstArg<Collection<State>>() } }
  }

  // Nothing known about any town, so each has room for the one quest every town may offer.
  private val sites = mockk<SettlementSiteIndex> { every { siteOf(any()) } returns null }
  private val offers = mockk<QuestOffers>(relaxed = true)
  private val seeds = object : QuestSeedSource {
    override fun seeds(): List<QuestSeed> {
      return stored.map { it.plan.seed }.filterNot { it.subject.index == GONE }
    }
  }

  private val quests = mockk<QuestService>(relaxed = true) { every { expireIfOverdue(any()) } returns false }

  private val planning = mockk<QuestPlanning>(relaxed = true)
  private val boards = mockk<TownBoardPosts> {
    every { isForBoard(any()) } answers { firstArg<StoredQuestPlan>().plan.startsAt.kind == WorldTarget.Kind.SETTLEMENT }
    every { post(any()) } answers { firstArg<StoredQuestPlan>().questId = BOARD_QUEST; true }
  }

  private val levels = mockk<TownQuestLevels> { every { hardestFor(any()) } returns 100 }

  private val director = QuestDirector(plans, listOf(seeds), sites, offers, quests, planning, boards, levels, QuestgenConfig())

  @Test
  fun `every round plans what is new before it offers`() {
    director.run()

    verify { planning.planNewSeeds() }
  }

  @Test
  fun `what a town asks for goes on the boards as a quest, and comes down when the town has enough again`() {
    val request = planned(artifact = 1, WorldTarget.settlement(HALE), score = 1.0)

    director.run()
    assertEquals(State.OFFERED to BOARD_QUEST, request.state to request.questId)

    stored.remove(request)
    val gone = StoredQuestPlan(lostRelicPlan(GONE, WorldTarget.settlement(HALE))).apply {
      state = State.OFFERED
      questId = BOARD_QUEST
    }
    stored += gone
    director.run()

    assertEquals(State.ENDED, gone.state)
    verify { quests.end(BOARD_QUEST, QuestStatus.WITHDRAWN) }
  }


  @Test
  fun `a quest nobody finished in time ends, and its plan is offered anew`() {
    val running = planned(artifact = 1, giverIn(HALE, household = 1), score = 1.0).apply {
      state = State.RUNNING
      questId = 5
    }
    every { quests.expireIfOverdue(5) } returns true

    director.run()

    assertEquals(State.OFFERED to null, running.state to running.questId)
  }


  @Test
  fun `carried news that reached its deadline is over, and is not offered again`() {
    val carried = StoredQuestPlan(carryNewsPlan(from = HALE, to = DUNMERE, rumourId = 12, giver = giverIn(HALE, household = 1))).apply {
      state = State.RUNNING
      questId = 6
    }
    stored += carried
    every { quests.expireIfOverdue(6) } returns true

    director.run()

    assertEquals(State.ENDED, carried.state)
  }

  @Test
  fun `a town offers its best plan and keeps the rest for later`() {
    val good = planned(artifact = 1, giverIn(HALE, household = 1), score = 0.9)
    val better = planned(artifact = 2, giverIn(HALE, household = 2), score = 1.4)
    val elsewhere = planned(artifact = 3, giverIn(DUNMERE, household = 1), score = 0.2)

    director.run()

    assertEquals(listOf(State.PLANNED, State.OFFERED, State.OFFERED), listOf(good, better, elsewhere).map { it.state })
    verify { offers.refresh() }

    director.run()
    assertEquals(State.PLANNED, good.state, "the town's one place is still taken")
  }

  @Test
  fun `a quest too hard for its town waits, and the town offers an easier one instead`() {
    every { levels.hardestFor(HALE) } returns 15
    val tooHard = planned(artifact = 1, giverIn(HALE, household = 1), score = 2.0, level = 60)
    val easy = planned(artifact = 2, giverIn(HALE, household = 2), score = 1.0, level = 12)

    director.run()

    assertEquals(State.PLANNED to State.OFFERED, tooHard.state to easy.state)
  }

  @Test
  fun `a plan whose cause is gone is withdrawn before anybody takes it`() {
    val found = planned(artifact = GONE, giverIn(HALE, household = 1), score = 2.0)
    val open = planned(artifact = 2, giverIn(HALE, household = 2), score = 1.0)

    director.run()

    assertEquals(State.ENDED, found.state)
    assertEquals(State.OFFERED, open.state)
  }

  private fun planned(artifact: Int, giver: WorldTarget, score: Double, level: Int = 80): StoredQuestPlan {
    return StoredQuestPlan(lostRelicPlan(artifact, giver, score, level = level)).also { stored += it }
  }

  private fun giverIn(town: Int, household: Int): WorldTarget {
    return WorldTarget.townsfolk(TownsfolkIdentity.of(town, household, 0))
  }

  private companion object {
    const val HALE = 3
    const val DUNMERE = 4
    const val GONE = 99
    const val BOARD_QUEST = 70L
  }
}
