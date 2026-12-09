package net.bestia.zone.questgen

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.bestia.worldgen.core.Actor
import net.bestia.worldgen.core.ActorType
import net.bestia.zone.entity.observe.WorldTarget
import net.bestia.zone.quest.QuestService
import net.bestia.zone.quest.QuestStatus
import net.bestia.zone.questgen.board.TownBoardPosts
import net.bestia.zone.questgen.offer.QuestDirector
import net.bestia.zone.questgen.offer.QuestOffers
import net.bestia.zone.questgen.offer.TownProvinces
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

  private val provinces = mockk<TownProvinces> { every { provinceOf(any()) } answers { firstArg<Int>() } }

  private val director = QuestDirector(plans, listOf(seeds), sites, offers, quests, planning, boards, levels, provinces, QuestgenConfig())

  @Test
  fun `every round plans what is new before it offers`() {
    director.run()

    verify { planning.planNewSeeds() }
  }

  @Test
  fun `a node that does not direct plans nothing and only reads what is offered`() {
    val onOtherNode = QuestDirector(
      plans, listOf(seeds), sites, offers, quests, planning, boards, levels, provinces, QuestgenConfig(), leases = { false },
    )

    onOtherNode.run()

    verify(exactly = 0) { planning.planNewSeeds() }
    verify { offers.refresh() }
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
  fun `a temple asks on the boards outside its town's budget`() {
    val relic = planned(artifact = 1, giverIn(HALE, household = 1), score = 1.4)
    val temple = StoredQuestPlan(templeNeedPlan(town = HALE, good = 7, amount = 60)).also { stored += it }

    director.run()

    assertEquals(State.OFFERED, relic.state)
    assertEquals(State.OFFERED to BOARD_QUEST, temple.state to temple.questId)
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
  fun `a province holds only so many races at once, so the rest of the world gets some too`() {
    every { provinces.provinceOf(any()) } returns MARCH
    val running = planned(artifact = 1, giverIn(HALE, household = 1), score = 3.0).apply { state = State.RUNNING }
    val second = planned(artifact = 2, giverIn(DUNMERE, household = 1), score = 2.0)
    val third = planned(artifact = 3, giverIn(FARFIELD, household = 1), score = 1.0)

    director.run()

    assertEquals(State.RUNNING, running.state)
    assertEquals(State.OFFERED to State.PLANNED, second.state to third.state)
  }

  @Test
  fun `a town's request does not count against the races of its province`() {
    every { provinces.provinceOf(any()) } returns MARCH
    planned(artifact = 1, giverIn(HALE, household = 1), score = 3.0).apply { state = State.RUNNING }
    planned(artifact = 2, giverIn(DUNMERE, household = 1), score = 2.0).apply { state = State.RUNNING }
    val request = StoredQuestPlan(lostRelicPlan(4, WorldTarget.settlement(FARFIELD)).let {
      it.copy(seed = it.seed.copy(kind = QuestSeed.Kind.TOWN_SHORTAGE, uniqueness = QuestSeed.Uniqueness.SHARED))
    }).also { stored += it }

    director.run()

    assertEquals(State.OFFERED, request.state)
  }

  @Test
  fun `a plan whose cause is gone is withdrawn before anybody takes it`() {
    val found = planned(artifact = GONE, giverIn(HALE, household = 1), score = 2.0)
    val open = planned(artifact = 2, giverIn(HALE, household = 2), score = 1.0)

    director.run()

    assertEquals(State.ENDED, found.state)
    assertEquals(State.OFFERED, open.state)
  }

  @Test
  fun `a quest about a seal ends with the seal, even while masters are on it`() {
    val sealQuest = sealPlan(monster = GONE).apply { state = State.RUNNING; questId = 71 }
    val race = planned(artifact = GONE, giverIn(HALE, household = 1), score = 2.0).apply { state = State.RUNNING; questId = 72 }

    director.run()

    assertEquals(State.ENDED, sealQuest.state)
    verify { quests.end(71, QuestStatus.WITHDRAWN) }
    assertEquals(State.RUNNING, race.state, "a race runs on to its own ending")
  }

  private fun sealPlan(monster: Int): StoredQuestPlan {
    val seed = QuestSeed(QuestSeed.Kind.SEAL_CRACKING, Actor(ActorType.MONSTER, monster), uniqueness = QuestSeed.Uniqueness.PERSONAL)
    return StoredQuestPlan(lostRelicPlan(3, giverIn(DUNMERE, household = 1)).copy(seed = seed)).also { stored += it }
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
    const val FARFIELD = 5
    const val MARCH = 1
    const val GONE = 99
    const val BOARD_QUEST = 70L
  }
}
