package net.bestia.zone.questgen

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.bestia.worldgen.core.Actor
import net.bestia.worldgen.core.ActorType
import net.bestia.worldgen.core.EventKind
import net.bestia.zone.account.persistence.Master
import net.bestia.zone.account.persistence.MasterRepository
import net.bestia.zone.chronicle.LivingChronicle
import net.bestia.zone.quest.QuestService
import net.bestia.zone.quest.QuestStageDoneEvent
import net.bestia.zone.questgen.ending.CultEndings
import net.bestia.zone.questgen.ending.QuestRewards
import net.bestia.zone.questgen.offer.QuestOffers
import net.bestia.zone.questgen.persistence.StoredQuestPlan
import net.bestia.zone.questgen.persistence.StoredQuestPlanRepository
import org.junit.jupiter.api.Test
import java.util.Optional
import kotlin.test.assertEquals

class CultEndingsTest {

  private val stored = StoredQuestPlan(cultPlan())
  private val plans = mockk<StoredQuestPlanRepository> { every { findByQuestId(QUEST) } returns stored }
  private val quests = mockk<QuestService>(relaxed = true)
  private val offers = mockk<QuestOffers>(relaxed = true)
  private val masters = mockk<MasterRepository> {
    every { findById(AYLA) } returns Optional.of(mockk<Master> { every { name } returns "Ayla" })
  }
  private val chronicle = mockk<LivingChronicle>(relaxed = true)

  private val rewards = mockk<QuestRewards>(relaxed = true)

  private val endings = CultEndings(plans, quests, offers, masters, chronicle, rewards)

  @Test
  fun `the first master to shelter the faithful lets the cult spread from their town, for everybody`() {
    endings.onStageDone(QuestStageDoneEvent(QUEST, AYLA, stage = 3, wasLast = false, choice = "shelter"))

    verify { chronicle.record(EventKind.CULT_SPREAD, listOf(CULT, Actor(ActorType.SETTLEMENT, FAITHFUL_TOWN)), by = LivingChronicle.Doer(AYLA, "Ayla")) }
    verify { quests.supersede(QUEST, AYLA, "Ayla") }
    assertEquals(StoredQuestPlan.State.ENDED, stored.state, "nobody may take the quest up any more")
  }

  @Test
  fun `the first master to expose them has the cult wiped out`() {
    endings.onStageDone(QuestStageDoneEvent(QUEST, AYLA, stage = 3, wasLast = false, choice = "expose"))

    verify { chronicle.record(EventKind.CULT_WIPED_OUT, listOf(CULT, HUNTERS), by = LivingChronicle.Doer(AYLA, "Ayla")) }
  }

  @Test
  fun `the hunters' town pays whoever told its guard where the faithful hide`() {
    every { quests.choicesOf(AYLA, QUEST) } returns listOf("expose")

    endings.onStageDone(QuestStageDoneEvent(QUEST, AYLA, stage = 4, wasLast = true))

    verify { rewards.payReturn(AYLA, ACCUSER_TOWN) }
  }

  @Test
  fun `a master who kept the secret gets nothing from the hunters`() {
    every { quests.choicesOf(AYLA, QUEST) } returns listOf("shelter")

    endings.onStageDone(QuestStageDoneEvent(QUEST, AYLA, stage = 4, wasLast = true))

    verify(exactly = 0) { rewards.payReturn(any(), any()) }
  }

  @Test
  fun `a step that is no choice decides nothing`() {
    endings.onStageDone(QuestStageDoneEvent(QUEST, AYLA, stage = 1, wasLast = false))

    verify(exactly = 0) { chronicle.record(any(), any(), any(), any()) }
  }

  private companion object {
    const val QUEST = 14L
    const val AYLA = 3L
  }
}
