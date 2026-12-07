package net.bestia.zone.questgen

import io.mockk.every
import io.mockk.mockk
import net.bestia.bnet.proto.OperationErrorProto.OpError
import net.bestia.zone.fact.FactService
import net.bestia.zone.quest.QuestService
import net.bestia.zone.questgen.offer.HeirloomRotation
import net.bestia.zone.questgen.offer.QuestOffers
import net.bestia.zone.questgen.persistence.StoredQuestPlan
import net.bestia.zone.questgen.persistence.StoredQuestPlanRepository
import net.bestia.zone.world.WorldService
import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull

class HeirloomOffersTest {

  private val born = Instant.parse("2026-01-01T00:00:00Z")
  private val worldService = mockk<WorldService> {
    every { record.createdAt } returns born
    every { record.seed } returns 5L
  }
  private val config = QuestgenConfig(newsMaxCarriers = 3, heirloomsPerTown = 2)

  private fun rotationOn(day: Long) = HeirloomRotation(worldService, config, Clock.fixed(born.plus(Duration.ofDays(day)), ZoneOffset.UTC))

  private fun stored(id: Long, town: Int, order: Int) = mockk<StoredQuestPlan> {
    every { this@mockk.id } returns id
    every { plan } returns heirloomPlan(town, site = 3, order = order)
  }

  @Test
  fun `a town shows a few families a week, and others the next`() {
    val families = (1..8).map { stored(it.toLong(), town = 4, order = it) } + stored(20, town = 9, order = 20)

    val thisWeek = rotationOn(day = 1).askingNow(families)
    val sameWeek = rotationOn(day = 6).askingNow(families)
    val weeksLater = (1..5).map { rotationOn(day = 7L * it + 1).askingNow(families) }

    assertEquals(3, thisWeek.size, "two of the town of eight, and the one family of the other")
    assertEquals(thisWeek, sameWeek)
    assertNotEquals(setOf(thisWeek), weeksLater.toSet(), "the town never shows anybody else")
  }

  @Test
  fun `any number of masters may look, but each brings it home once`() {
    val running = StoredQuestPlan(heirloomPlan(town = 4, site = 3, order = 1)).apply {
      state = StoredQuestPlan.State.RUNNING
      questId = QUEST
    }
    val plans = mockk<StoredQuestPlanRepository> { every { findLocked(PLAN) } returns running }
    val quests = mockk<QuestService>(relaxed = true) {
      every { accept(any(), QUEST) } returns null
      every { holdersOf(QUEST) } returns (1L..50L).toSet()
    }
    val facts = mockk<FactService> {
      every { factsOf(NEWCOMER) } returns emptySet()
      every { factsOf(RETURNED) } returns setOf(QuestOffers.doneOf(PLAN))
      every { learn(any(), any(), any()) } returns true
    }
    val offers = QuestOffers(plans, quests, facts, mockk(relaxed = true), config, rotationOn(day = 1))

    assertNull(offers.accept(NEWCOMER, PLAN))
    assertEquals(OpError.REQUEST_REFUSED, offers.accept(RETURNED, PLAN))
  }

  private companion object {
    const val PLAN = 30L
    const val QUEST = 31L
    const val NEWCOMER = 9L
    const val RETURNED = 10L
  }
}
